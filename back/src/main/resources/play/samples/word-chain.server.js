// 끝말잇기 아레나 — 서버 스크립트 (GraalJS)
//
// v1 끝말잇기와 같은 규칙으로 여러 명이 한 맵에서 차례로 단어를 낸다. 혼자면 봇과 대결한다.
//  - 두 글자 이상의 한글, 앞 단어의 끝 글자로 시작(두음법칙 포함), 이번 판에서 처음 쓰는 단어, 표준국어대사전의 명사
//  - 차례마다 20초. 시간 안에 못 내거나 나가면 탈락하고, 마지막 한 사람이 이긴다
//
// 쓰는 플랫폼 기능
//  - players.onChat      : 채팅으로 단어를 받는다
//  - part.text           : 전광판(Board)과 발판 이름표에 글자 표시
//  - player.teleport     : 시작하면 각자 발판 위로 이동
//  - korean.isNoun       : 표준국어대사전 명사 확인 (사전 키 없이 플랫폼이 확인해 준다)
//  - korean.randomNoun   : 봇이 낼 단어 고르기
//  - korean.allowedFirstChars : 두음법칙 (력 → 력/역)
//  - every / after       : 차례 시간 재기, 봇 차례
//  - datastore           : 누적 승수 저장

const TURN_SEC = 20; // v1 끝말잇기와 같다
const BOT_PICK_TRIES = 10; // 이미 쓴 단어가 나오면 다시 고르는 횟수. 후보의 70%를 썼어도 열 번 모두 겹칠 확률은 약 3%

const board = workspace.find('Board');
const pads = workspace.findAll('Pad');
const BOT = { id: 'bot', name: '🤖 봇', isBot: true };

let game = null; // 진행 중이면 { order, alive, turn, lastWord, used, timeLeft, busy, padOf }
let resetting = false; // 게임이 끝나고 발판을 되돌리는 동안은 새 게임을 시작하지 않는다

// ---------------------------------------------------------------- 규칙 (v1 과 같은 순서·문구)
/** 이을 수 있는 첫 글자 안내. '력' → "'력' 또는 '역'" */
const allowedText = (last) => korean.allowedFirstChars(last).map((ch) => "'" + ch + "'").join(' 또는 ');

/** 사전을 보지 않고 할 수 있는 검사. 어기면 안내 문구, 통과하면 null */
function checkRules(word) {
  if (word.length < 2) return '단어는 2글자 이상이어야 합니다.';
  if (!/^[가-힣]+$/.test(word)) return '한글 단어만 입력할 수 있습니다.';
  if (game.lastWord && !korean.canFollow(game.lastWord, word)) return allowedText(game.lastWord) + '(으)로 시작하는 단어를 입력해 주세요.';
  if (game.used.has(word)) return '이번 대전에서 이미 사용한 단어입니다.';
  return null;
}

/** 봇이 낼 단어. 이을 단어가 없으면 null. 사전이 고장 나면 예외. 기다리는 동안 게임이 끝날 수 있어 g 를 받는다 */
async function botFindWord(g) {
  // 봇은 늘 사람 다음 차례라 앞 단어가 있다. 혹시 없으면 아무 글자로 시작한다
  const starts = g.lastWord ? korean.allowedFirstChars(g.lastWord) : ['가'];
  for (const ch of starts.sort(() => Math.random() - 0.5)) {
    for (let i = 0; i < BOT_PICK_TRIES; i++) {
      const word = await korean.randomNoun({ startsWith: ch });
      if (game !== g) return null; // 그 사이 시간 초과로 게임이 끝났다
      if (word === null) break; // 이 글자로 시작하는 명사가 없다
      if (!g.used.has(word)) return word;
    }
  }
  return null;
}

// ---------------------------------------------------------------- 진행
const current = () => game.order[game.turn];

function updateBoard(note) {
  if (!game) return;
  const who = current().name;
  if (!game.lastWord) {
    board.text = '아무 단어로 시작!\n' + who + ' 차례 · ' + game.timeLeft + '초' + (note ? '\n' + note : '');
  } else {
    const next = korean.allowedFirstChars(game.lastWord).join('/');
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
  broadcast('끝말잇기 시작! 차례가 되면 채팅으로 단어를 입력하세요. (한 차례 ' + TURN_SEC + '초)');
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

function accept(p, word) {
  game.used.add(word);
  game.lastWord = word;
  broadcast(p.name + ': ' + word);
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
  const broken = checkRules(word);
  if (broken) return player.message(broken);

  const g = game;
  g.busy = true; // 사전 확인하는 동안 시간을 멈춘다. 사전이 늦게 답하는 것은 플레이어 탓이 아니다
  updateBoard('사전 확인 중...');
  let noun;
  try {
    noun = await korean.isNoun(word); // 기다리는 동안에도 게임(틱)은 계속 돈다
  } catch (e) {
    // 사전 장애나 한도 초과. 멀쩡한 단어를 틀렸다고 하지 않고 다시 내게 한다
    player.message('사전 확인 실패: ' + e.message + ' (다시 입력하세요)');
  }
  g.busy = false;
  if (game !== g || current() !== player) return; // 그 사이 게임이 끝났거나 차례가 바뀜
  if (noun === undefined) return updateBoard();
  if (!noun) {
    player.message('사전에 없는 단어이거나 명사가 아닙니다.');
    return updateBoard();
  }
  accept(player, word);
}

async function botMove() {
  if (!game || !current().isBot || game.botThinking) return;
  const g = game;
  // 봇이 고르는 동안에는 시간을 멈추지 않는다. 사전이 느리거나 고장 나도 봇 차례는 20초 안에 끝난다
  g.botThinking = true;
  let word;
  try {
    word = await botFindWord(g);
  } catch (e) {
    print('봇 단어 고르기 실패:', e.message);
  }
  g.botThinking = false;
  if (game !== g || !current().isBot) return; // 그 사이 시간 초과로 끝났다
  if (word === undefined) {
    // 사전이 잠깐 안 되면 다시 고른다. 그동안 시간은 흐르므로 계속 안 되면 시간 초과로 진다
    after(2, botMove);
    return;
  }
  if (word) accept(BOT, word);
  else eliminate(BOT, '이을 단어를 못 찾음');
}

// ---------------------------------------------------------------- 이벤트
players.onChat((player, text) => {
  if (!game) {
    if (text === '!시작') startGame();
    return;
  }
  // 한글로만 된 채팅을 단어로 본다. 'ㅋㅋ'나 영어 같은 잡담은 그냥 채팅이다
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
