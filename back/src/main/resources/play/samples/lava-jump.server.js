// 용암 점프맵: 서버에서 실행되는 스크립트
// 블록은 이름으로 찾는다. 에디터에서 이름이 'Lava', 'Checkpoint', 'MovingStep'인 블록을 더 놓으면 코드를 고치지 않아도 똑같이 동작한다.

const RESTART_SECONDS = 5; // 골인하고 몇 초 뒤에 처음부터 다시 할지
const MESSAGE_GAP = 3000; // 용암 안내를 다시 보여 주기까지 기다리는 시간 (1000 = 1초)
const MOVE_DISTANCE = 8; // 움직이는 발판이 오른쪽으로 가는 거리
const MOVE_SECONDS = 2; // 한쪽 끝에서 반대쪽 끝까지 걸리는 시간(초). 너무 빠르면 올라타기 어렵다

const goal = workspace.find('Goal');
const recordSign = workspace.find('RecordSign');

// 플레이어마다 따로 적어 두는 이번 판의 상태. 플레이어 id로 찾으므로 여럿이 함께 해도 섞이지 않는다.
const runs = new Map();

// 0.1초까지만 남긴다. 예: 23456 → 23.5
const toSeconds = (ms) => Math.round(ms / 100) / 10;

// 1) 새 판 시작: 시간을 0부터 재고 체크포인트를 지운다
function startRun(player) {
  runs.set(player.id, { startedAt: Date.now(), checkpoint: null, finished: false, lavaMessageAt: 0 });
  player.respawnPosition = null; // 되살아날 자리를 시작 지점으로 되돌린다
  player.screenText = '🏃 체크포인트까지 가 보세요\nR: 처음으로 돌아가기'; // 화면 위쪽에 계속 떠 있는 글자
}

players.onJoin((player) => {
  startRun(player);
  player.message('용암을 피해 GOAL까지 가 보세요! 스페이스바로 점프하고, 막히면 R로 돌아가요');
});

// 나간 사람의 상태는 지운다. 안 지우면 계속 쌓인다.
players.onLeave((player) => runs.delete(player.id));

// 2) 용암: 되살아날 자리로 보낸다. 체크포인트를 밟았으면 그 위, 아니면 시작 지점이다
function touchLava(player) {
  const run = runs.get(player.id);
  player.respawn();

  // 되돌리기는 매번 하고, 안내는 가끔만 해서 메시지가 쏟아지지 않게 한다
  if (Date.now() - run.lavaMessageAt < MESSAGE_GAP) return;
  run.lavaMessageAt = Date.now();
  player.message(run.checkpoint ? '🔥 앗 뜨거워! 체크포인트에서 다시 시작해요' : '🔥 앗 뜨거워! 처음부터 다시 시작해요');
}
for (const lava of workspace.findAll('Lava')) lava.onTouched(touchLava);

// 3) 체크포인트: 마지막으로 밟은 곳을 되살아날 자리로 정한다. 용암에 닿아도, 맵 밖으로 떨어져도, R을 눌러도 여기로 온다
function touchCheckpoint(player, part) {
  const run = runs.get(player.id);
  if (run.finished || run.checkpoint === part) return; // 이미 골인했거나 이미 밟은 곳
  run.checkpoint = part;
  const [x, y, z] = part.position;
  player.respawnPosition = [x, y + 3, z]; // 캐릭터의 중심 위치라서 블록보다 조금 위로 정한다
  player.screenText = '🚩 체크포인트 통과! GOAL까지 가 보세요\nR: 체크포인트로 돌아가기';
  player.message('🚩 체크포인트! 이제 용암에 닿으면 여기서 다시 시작해요');
}
for (const checkpoint of workspace.findAll('Checkpoint')) checkpoint.onTouched(touchCheckpoint);

// 4) R 키: 되살아날 자리로 돌아간다. 시간은 계속 잰다
players.onKey('R', (player) => {
  if (runs.get(player.id).finished) return; // 골인했으면 곧 저절로 처음부터 다시 한다
  player.respawn();
});

// 5) 움직이는 발판: 두 자리를 오간다. 위에 선 사람도 함께 싣고 간다
async function moveBackAndForth(part) {
  const [x, y, z] = part.position;
  // moveTo는 도착하면 true, 중간에 끊기면(블록을 지웠을 때 등) false를 준다. false를 받으면 반복을 멈춘다
  let moving = true;
  while (moving) {
    moving = (await part.moveTo([x + MOVE_DISTANCE, y, z], MOVE_SECONDS)) && (await part.moveTo([x, y, z], MOVE_SECONDS));
  }
}
for (const step of workspace.findAll('MovingStep')) moveBackAndForth(step);

// 6) 골: 걸린 시간을 알리고 기록을 남긴 뒤, 잠시 후 처음부터 다시 한다
goal.onTouched((player) => {
  const run = runs.get(player.id);
  if (run.finished) return; // 골 위에서 뛰어도 한 번만 센다
  run.finished = true;

  // 다시 시작하는 예약부터 한다. 아래에서 오류가 나도 이 사람이 골에 갇히지 않는다.
  after(RESTART_SECONDS, () => {
    if (!player.online) return; // 기다리는 동안 나갔다
    startRun(player);
    player.respawn();
  });

  const seconds = toSeconds(Date.now() - run.startedAt);
  player.screenText = '🎉 골인! ' + seconds + '초';
  broadcast('🎉 ' + player.name + ' 님 골인! ' + seconds + '초');
  player.message(RESTART_SECONDS + '초 뒤에 처음부터 다시 시작해요');

  // 내 최고 기록은 순위표에 보여 준다. 방에서 나가면 사라진다.
  const myBest = player.getStat('최고 기록(초)');
  if (myBest === undefined || seconds < myBest) player.setStat('최고 기록(초)', seconds);

  // 서버 최고 기록은 datastore에 저장한다. 서버를 껐다 켜도 남는다.
  const best = datastore.get('best');
  if (!best || seconds < best.seconds) {
    datastore.set('best', { name: player.name, seconds });
    broadcast('🏆 서버 최고 기록이에요!');
  }
  showRecord(); // 다른 방에서 세운 기록도 보이게, 신기록이 아니어도 다시 쓴다
});

// 7) 시작 지점의 전광판에 서버 최고 기록을 쓴다. 전광판을 지운 맵에서는 건너뛴다
function showRecord() {
  const best = datastore.get('best');
  if (best && recordSign) recordSign.text = '서버 최고 기록\n' + best.name + ' ' + best.seconds + '초';
}
showRecord();
