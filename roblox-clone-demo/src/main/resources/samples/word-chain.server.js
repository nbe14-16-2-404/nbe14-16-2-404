// 끝말잇기 아레나 — 서버 스크립트 (GraalJS)
//
// 쓰는 플랫폼 기능
//  - players.onChat   : 채팅으로 단어를 받는다
//  - part.text        : 전광판(Board)과 발판 이름표에 글자 표시
//  - player.teleport  : 시작하면 각자 발판 위로 이동
//  - http.fetch       : 표준국어대사전으로 단어 확인 (게임 설정에 STDICT_KEY 가 있을 때만)
//  - every / after    : 차례 시간 재기, 봇 차례
//  - datastore        : 누적 승수 저장
//
// 사전 키가 없으면 단어 검사 없이(한글 2글자 이상이면 통과) 진행하고, 봇은 아래 내장 단어 목록을 쓴다.

const TURN_SEC = 15;
const DICT_URL = 'https://kdict.korean.go.kr/standard/api/search.do';

const board = workspace.find('Board');
const pads = workspace.findAll('Pad');
const BOT = { id: 'bot', name: '🤖 봇', isBot: true };

// 봇용 내장 단어 (사전 키가 없을 때)
const WORDS = ('사과 과자 자동차 차표 표범 범인 인형 형제 제비 비행기 기차 차례 예술 술래 기린 인사 사자 자전거 거미 미소 ' +
  '소나무 무지개 개구리 리본 고래 고구마 마늘 늑대 대나무 감자 자석 석유 유리 이불 불꽃 꽃병 병원 원숭이 이사 사탕 ' +
  '탕수육 육지 지구 구름 구두 두부 부채 채소 소금 금붕어 어머니 이마 마술 병아리 이야기 기억 억새 새우 우산 산책 ' +
  '책상 상자 자연 연필 필통 통장 장미 미술 박수 수영 영화 화분 분수 수건 건물 물고기 기타 타조 조개 개미 미역 ' +
  '역사 사진 진주 주사위 위치 치즈 공원 막대 대문 문어 어부 가방 방석 석탄 탄산 산호 호랑이 이름 나비 비누 누나 ' +
  '나무 무대 대학 학교 교실 실내 내일 일기 기름 장갑 갑옷 이웃 웃음 음식 식빵 빵집 집게 게임 임금 금요일 일요일 ' +
  '요리 이모 모자 자두 두더지 지도 도시 시계 계단 단추 추석 석류 유령 영어 어깨 깨소금 금메달 달력 역도 노래 ' +
  '도토리 래프팅 팅커벨 양말 말벌 벌레 레몬 몬스터 터널 널빤지 지하철 철도 도로 노을 을지로 로봇 봇짐 짐수레 ' +
  '수레 레슬링 링거 거울 울타리 리듬 음료수 수박 박물관 관광 광장 장난감 감기 기온 온도 도자기 기쁨 냄비 비둘기').split(' ');

let game = null; // 진행 중이면 { order, alive, turn, lastWord, used, timeLeft, busy, padOf }
let resetting = false; // 게임이 끝나고 발판을 되돌리는 동안은 새 게임을 시작하지 않는다
const dictOn = http.hasSecret('STDICT_KEY');

// ---------------------------------------------------------------- 두음법칙
// 끝 글자 → 첫 글자 방향으로 한 번만 적용 (단어장 프로젝트 DueumRule.java 와 같은 규칙)
const HANGUL_START = 0xAC00, JUNG = 21, JONG = 28;
const RIEUL_TO_IEUNG = [2, 6, 7, 12, 17, 20]; // ㅑ ㅕ ㅖ ㅛ ㅠ ㅣ
const RIEUL_TO_NIEUN = [0, 1, 8, 11, 13, 18]; // ㅏ ㅐ ㅗ ㅚ ㅜ ㅡ
const NIEUN_TO_IEUNG = [6, 12, 17, 20];       // ㅕ ㅛ ㅠ ㅣ

function allowedFirstChars(lastChar) {
  const code = lastChar.charCodeAt(0);
  if (code < HANGUL_START || code > 0xD7A3) return [lastChar];
  const off = code - HANGUL_START;
  const cho = Math.floor(off / (JUNG * JONG)), jung = Math.floor((off % (JUNG * JONG)) / JONG), jong = off % JONG;
  let to = null;
  if (cho === 5 && RIEUL_TO_IEUNG.includes(jung)) to = 11;      // ㄹ → ㅇ
  else if (cho === 5 && RIEUL_TO_NIEUN.includes(jung)) to = 2;  // ㄹ → ㄴ
  else if (cho === 2 && NIEUN_TO_IEUNG.includes(jung)) to = 11; // ㄴ → ㅇ
  if (to === null) return [lastChar];
  return [lastChar, String.fromCharCode(HANGUL_START + (to * JUNG + jung) * JONG + jong)];
}

// ---------------------------------------------------------------- 사전 (http.fetch)
async function searchDictionary(params) {
  const res = await http.fetch(DICT_URL, {
    query: Object.assign({ key: http.secret('STDICT_KEY'), req_type: 'json', advanced: 'y', pos: 1 }, params),
  });
  if (!res.ok) throw new Error('사전 API 오류 (HTTP ' + res.status + ')');
  const text = res.text.trim();
  if (text === '') return []; // 결과가 없으면 빈 응답
  const body = JSON.parse(text);
  if (body.error) throw new Error('사전 API 오류: ' + (body.error.message || body.error.error_code));
  const items = (body.channel && body.channel.item) || [];
  return items.filter((it) => it.pos === '명사').map((it) => {
    const sense = Array.isArray(it.sense) ? it.sense[0] : it.sense;
    return { word: String(it.word || '').replace(/[-^\s]/g, ''), meaning: sense ? String(sense.definition || '') : '' };
  });
}

/** 사전에 있으면 { word, meaning }, 없으면 null. 사전 미연결이면 그냥 통과 */
async function lookup(word) {
  if (!dictOn) return { word, meaning: '' };
  const items = await searchDictionary({ q: word, method: 'exact', num: 10 });
  return items.find((it) => it.word === word) || null;
}

async function botFindWord() {
  const starts = game.lastWord ? allowedFirstChars(game.lastWord[game.lastWord.length - 1]) : null;
  const ok = (w) => /^[가-힣]{2,}$/.test(w) && !game.used.has(w) && (!starts || starts.includes(w[0]));
  if (dictOn && starts) {
    for (const ch of starts) {
      const found = (await searchDictionary({ q: ch, method: 'start', num: 15 })).filter((it) => ok(it.word));
      if (found.length) return found[Math.floor(Math.random() * found.length)];
    }
  }
  const candidates = WORDS.filter(ok);
  if (!candidates.length) return null;
  return { word: candidates[Math.floor(Math.random() * candidates.length)], meaning: '' };
}

// ---------------------------------------------------------------- 진행
const current = () => game.order[game.turn];

function updateBoard(note) {
  if (!game) return;
  const who = current().name;
  if (!game.lastWord) {
    board.text = '아무 단어로 시작!\n' + who + ' 차례 · ' + game.timeLeft + '초';
  } else {
    const next = allowedFirstChars(game.lastWord[game.lastWord.length - 1]).join('/');
    board.text = game.lastWord + '\n' + who + ' 차례 · ' + game.timeLeft + '초 · ' + next + '(으)로' + (note ? '\n' + note : '');
  }
  for (const p of game.order) {
    const pad = game.padOf.get(p.id);
    if (game.alive.has(p.id)) pad.color = p === current() ? '#00b894' : '#636e72';
  }
}

function startGame() {
  if (resetting) return;
  const list = players.all().slice(0, pads.length);
  if (list.length === 0) return;
  if (list.length === 1) list.push(BOT); // 혼자면 봇과 대결
  game = { order: list, alive: new Set(list.map((p) => p.id)), turn: 0, lastWord: null,
    used: new Set(), timeLeft: TURN_SEC, busy: false, padOf: new Map() };
  list.forEach((p, i) => {
    const pad = pads[i];
    game.padOf.set(p.id, pad);
    Object.assign(pad, { transparency: 0, canCollide: true, color: '#636e72', text: p.name });
    const [x, y, z] = pad.position;
    if (!p.isBot) p.teleport([x, y + pad.size[1] / 2 + 2.1, z]);
  });
  broadcast('끝말잇기 시작! 차례가 되면 채팅으로 단어를 입력하세요.' + (dictOn ? '' : ' (사전 미연결: 단어 검사 생략)'));
  updateBoard();
  if (current().isBot) after(1.5, botMove);
}

function nextTurn() {
  for (let i = 1; i <= game.order.length; i++) {
    const idx = (game.turn + i) % game.order.length;
    if (game.alive.has(game.order[idx].id)) { game.turn = idx; break; }
  }
  game.timeLeft = TURN_SEC;
  updateBoard();
  if (current().isBot) after(1.5, botMove);
}

function accept(p, entry) {
  game.used.add(entry.word);
  game.lastWord = entry.word;
  broadcast(p.name + ': ' + entry.word + (entry.meaning ? ' — ' + entry.meaning.slice(0, 40) : ''));
  nextTurn();
}

function eliminate(p, reason) {
  if (!game || !game.alive.has(p.id)) return;
  const wasTurn = current().id === p.id;
  game.alive.delete(p.id);
  const pad = game.padOf.get(p.id);
  pad.color = '#d63031';
  after(0.4, () => { pad.transparency = 1; pad.canCollide = false; }); // 발판이 사라져 용암으로
  broadcast(p.name + ' 탈락! (' + reason + ')');
  if (game.alive.size <= 1) {
    const winner = game.order.find((x) => game.alive.has(x.id));
    endGame(winner);
  } else if (wasTurn) {
    nextTurn();
  }
}

function endGame(winner) {
  const g = game;
  game = null;
  if (winner && !winner.isBot && winner.online) {
    const key = 'wins:' + winner.name;
    const wins = (datastore.get(key) || 0) + 1;
    datastore.set(key, wins);
    winner.setStat('승리', wins);
  }
  board.text = (winner ? '🏆 ' + winner.name + ' 승리!' : '무승부') + '\n단어 ' + g.used.size + '개 · !시작 으로 다시';
  resetting = true;
  after(4, () => {
    resetting = false;
    for (const pad of pads) Object.assign(pad, { transparency: 0, canCollide: true, color: '#636e72', text: '' });
    for (const p of players.all()) p.respawn();
  });
}

async function submit(player, word) {
  if (game.busy) return;
  if (word.length < 2) return player.message('두 글자 이상 입력하세요');
  if (game.lastWord) {
    const allowed = allowedFirstChars(game.lastWord[game.lastWord.length - 1]);
    if (!allowed.includes(word[0])) return player.message(allowed.join(' 또는 ') + '(으)로 시작해야 해요');
  }
  if (game.used.has(word)) return player.message('이미 나온 단어예요');

  const g = game;
  g.busy = true; // 사전 확인하는 동안 시간을 멈춘다
  updateBoard('사전 확인 중...');
  let entry;
  try {
    entry = await lookup(word); // ← 외부 API. 기다리는 동안에도 게임(틱)은 계속 돈다
  } catch (e) {
    player.message('사전 확인 실패: ' + e.message + ' (다시 입력하세요)');
  }
  g.busy = false;
  if (game !== g || current() !== player) return; // 그 사이 게임이 끝났거나 차례가 바뀜
  if (entry === undefined) return updateBoard();
  if (!entry) {
    player.message('"' + word + '" 은(는) 사전에 없는 명사예요');
    return updateBoard();
  }
  accept(player, entry);
}

async function botMove() {
  if (!game || !current().isBot) return;
  const g = game;
  g.busy = true;
  let entry = null;
  try {
    entry = await botFindWord();
  } catch (e) {
    print('봇 사전 검색 실패:', e.message);
  }
  if (game !== g) return;
  g.busy = false;
  if (entry) accept(BOT, entry);
  else eliminate(BOT, '이을 단어를 못 찾음');
}

// ---------------------------------------------------------------- 이벤트
players.onChat((player, text) => {
  if (!game) {
    if (text === '!시작') startGame();
    return;
  }
  if (current() === player && /^[가-힣]+$/.test(text)) submit(player, text);
});

every(1, () => {
  if (!game || game.busy) return;
  game.timeLeft--;
  if (game.timeLeft <= 0) eliminate(current(), '시간 초과');
  else updateBoard();
});

players.onLeave((player) => { if (game) eliminate(player, '나감'); });

players.onJoin((player) => {
  player.setStat('승리', datastore.get('wins:' + player.name) || 0);
  player.message(game ? '게임 진행 중이에요. 끝나면 !시작 으로 참가하세요' : '채팅(Enter)에 !시작 을 입력하면 게임이 시작돼요');
});

for (const lava of workspace.findAll('Lava')) lava.onTouched((player) => player.respawn());
