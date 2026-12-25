// 콩콩 점프 대모험: 물음표 상자를 치고 적을 밟으며 깃발까지 달리는 2D 점프 게임
const { dress, EYES, SPOTS } = require('shapes');

const BIG = 1.4;
const TIME_LIMIT = 150; // 초
const SHOES = 'JUMP_SHOES'; // 상점에서 파는 상품
const runs = new Map(); // 플레이어마다 따로 갖는 기록

function show(player) {
  const run = runs.get(player.id);
  player.setStat('동전', run.coins);
  player.setStat('점수', run.score);
  player.setStat('목숨', run.lives);
}

function wearShoes(player) {
  player.jumpPower = player.owns(SHOES) ? 42 : 34;
}

function start(player) {
  runs.set(player.id, { lives: 3, coins: 0, score: 0, safeUntil: 0, starUntil: 0, endsAt: Date.now() + TIME_LIMIT * 1000, done: false });
  player.scale = 1;
  player.walkSpeed = 14;
  player.variableJump = true; // 짧게 누르면 낮게 뛴다
  player.respawnPosition = null;
  player.setKeyLabel('E', '');
  player.setKeyLabel('B', '');
  wearShoes(player);
  show(player);
}

function gain(player, coins, score) {
  const run = runs.get(player.id);
  run.coins += coins;
  run.score += score;
  show(player);
}

function loseLife(player, why) {
  const run = runs.get(player.id);
  if (!run || run.done) return;
  run.lives -= 1;
  player.scale = 1;
  if (run.lives > 0) {
    player.message(why + ' 남은 목숨 ' + run.lives);
    run.endsAt = Date.now() + TIME_LIMIT * 1000;
    show(player);
  } else {
    player.message('게임 오버! 처음부터 다시 시작해요');
    start(player);
  }
  player.respawn();
}

function hurt(player) {
  const run = runs.get(player.id);
  if (!run || run.done || Date.now() < run.safeUntil) return;
  run.safeUntil = Date.now() + 1500;
  if (player.scale > 1) {
    player.scale = 1;
    player.message('몸이 작아졌어요. 목숨은 그대로예요');
  } else {
    loseLife(player, '적에게 부딪혔어요!');
  }
}

// 1) 동전
function setupCoin(coin) {
  const { position, size, color } = coin;
  coin.onTouched((player) => {
    if (!coin.alive) return;
    coin.destroy();
    gain(player, 1, 10);
    after(20, () => setupCoin(workspace.create({ name: 'Coin', shape: 'Ball', position, size, color, canCollide: false })));
  });
}
workspace.findAll('Coin').forEach(setupCoin);

// 2) 물음표 상자: 머리로 아래에서 치면 선물이 나온다
function setupQuestion(box, gift) {
  const { position: home, color } = box;
  let used = false;
  box.onTouched(async (player, _, side) => {
    if (used || side !== 'bottom') return;
    used = true;
    box.color = '#8a7a66';
    box.text = '';
    gift(player, home);
    await box.moveTo([home[0], home[1] + 0.6, 0], 0.1);
    await box.moveTo(home, 0.1);
    after(20, () => { used = false; box.color = color; box.text = '?'; });
  });
}
workspace.findAll('CoinBox').forEach((box) => setupQuestion(box, (player) => gain(player, 1, 20)));
workspace.findAll('MushroomBox').forEach((box) => setupQuestion(box, (_, home) => dropMushroom(home)));
workspace.findAll('StarBox').forEach((box) => setupQuestion(box, (player) => {
  runs.get(player.id).starUntil = Date.now() + 8000;
  player.walkSpeed = 18;
  player.message('8초 동안 무적이에요! 적을 그냥 지나가세요');
}));

// 3) 벽돌: 커진 몸으로 치면 부서지고, 작으면 들썩이기만 한다
function setupBrick(brick) {
  const { position, size, color } = brick;
  let busy = false;
  brick.onTouched(async (player, _, side) => {
    if (busy || !brick.alive || side !== 'bottom') return;
    if (player.scale > 1) {
      brick.destroy();
      gain(player, 0, 5);
      after(20, () => setupBrick(workspace.create({ name: 'Brick', position, size, color })));
      return;
    }
    busy = true;
    await brick.moveTo([position[0], position[1] + 0.5, 0], 0.1);
    await brick.moveTo(position, 0.1);
    busy = false;
  });
}
workspace.findAll('Brick').forEach(setupBrick);

// 4) 커지는 버섯
async function dropMushroom([x, y]) {
  const cap = workspace.create({ name: 'Mushroom', shape: 'Ball', position: [x, y + 2.4, 0], size: [2.4, 2.4, 2.4], color: '#ff9f1c', canCollide: false });
  const mushroom = dress(cap, SPOTS);
  cap.onTouched((player) => {
    if (!cap.alive) return;
    mushroom.destroy();
    player.scale = BIG;
    gain(player, 0, 100);
    player.message('몸이 커졌어요! 이제 벽돌을 부술 수 있어요');
  });
  after(10, () => { if (cap.alive) mushroom.destroy(); });
  await mushroom.moveTo([x + 3.2, y + 2.4], 0.6);
  await mushroom.moveTo([x + 3.2, 1.2], 0.6);
}

// 5) 적: 좌우로 걸어 다닌다. 위에서 밟으면 사라지고, 옆에서 닿으면 다친다
function setupEnemy(enemy) {
  const { position, size, color } = enemy;
  const [x, y] = position;
  const body = dress(enemy, EYES);
  enemy.onTouched((player, _, side) => {
    const run = runs.get(player.id);
    if (!run || !enemy.alive) return;
    const hasStar = Date.now() < run.starUntil;
    if (side !== 'top' && !hasStar) return hurt(player);
    body.destroy();
    if (side === 'top') player.launch(26);
    gain(player, 0, 50);
    after(20, () => setupEnemy(workspace.create({ name: 'Enemy', shape: 'Ball', position, size, color, canCollide: false })));
  });
  (async () => {
    let going = true;
    while (going && enemy.alive) going = (await body.moveTo([x - 4, y], 1)) && (await body.moveTo([x + 4, y], 2)) && (await body.moveTo([x, y], 1));
  })();
}
workspace.findAll('Enemy').forEach(setupEnemy);

// 6) 파이프: 위에 올라서면 E로 들어간다
const pipe = workspace.find('Pipe');
const exit = workspace.find('ExitPipe');
const shop = workspace.find('Shop');
players.onKey('E', (player) => {
  if (pipe.touchingPlayers().includes(player)) player.teleport([102, -37.5, 0]);
  else if (exit.touchingPlayers().includes(player)) player.teleport([56, 2.5, 0]);
});
for (const [part, key, label] of [[pipe, 'E', '파이프로 들어가기'], [exit, 'E', '밖으로 나가기'], [shop, 'B', '점프 신발 사기']]) {
  part.onTouched((player) => {
    if (part === shop && player.owns(SHOES)) return;
    player.setKeyLabel(key, label);
  });
  part.onTouchEnded((player) => player.setKeyLabel(key, ''));
}

// 7) 상점: 점프 신발을 사면 계속 더 높이 뛴다
players.onKey('B', (player) => {
  if (!shop.touchingPlayers().includes(player)) return;
  if (player.owns(SHOES)) return player.message('점프 신발은 이미 신고 있어요');
  if (!market.hasProduct(SHOES)) return player.message('아직 파는 물건이 없어요');
  const { ok, reason } = market.prompt(player, SHOES);
  if (!ok) player.message(reason);
});
players.onPurchase((player, code) => {
  if (code !== SHOES) return;
  wearShoes(player);
  player.setKeyLabel('B', '');
  player.message('점프 신발을 신었어요! 더 높이 뛸 수 있어요');
});

// 8) 구덩이, 중간 깃발, 오르내리는 발판, 도착 깃발
workspace.findAll('Pit').forEach((pit) => pit.onTouched((player) => loseLife(player, '구덩이에 빠졌어요!')));

const checkpoint = workspace.find('Checkpoint');
checkpoint.onTouched((player) => {
  if (player.respawnPosition) return;
  player.respawnPosition = [checkpoint.position[0], 2.5, 0];
  player.message('중간 깃발! 이제 여기서 다시 시작해요');
});

const lift = workspace.find('Lift');
(async () => {
  const [x, y] = lift.position;
  while (true) {
    await lift.moveTo([x, y + 5, 0], 3);
    await lift.moveTo([x, y, 0], 3);
  }
})();

workspace.find('Goal').onTouched((player) => {
  const run = runs.get(player.id);
  if (!run || run.done) return;
  run.done = true;
  const left = Math.max(0, Math.ceil((run.endsAt - Date.now()) / 1000));
  gain(player, 0, left + Math.round(player.position[1]) * 20); // 높은 곳을 잡을수록 점수가 크다
  player.walkSpeed = 0;
  player.screenText = '도착! 점수 ' + run.score;
  broadcast(player.name + ' 님이 동전 ' + run.coins + '개를 모아 도착했어요!');
  after(6, () => { if (player.online) { start(player); player.respawn(); } });
});

// 9) 깜빡임과 남은 시간
every(0.1, () => {
  for (const player of players.all()) {
    const run = runs.get(player.id);
    if (!run) continue;
    const now = Date.now();
    if (run.starUntil && now >= run.starUntil) {
      run.starUntil = 0;
      if (!run.done) player.walkSpeed = 14;
    }
    const blinking = now < run.safeUntil || now < run.starUntil;
    const look = blinking && Math.floor(now / 150) % 2 ? 0.6 : 0;
    if (player.transparency !== look) player.transparency = look;
  }
});
every(1, () => {
  for (const player of players.all()) {
    const run = runs.get(player.id);
    if (!run || run.done) continue;
    const left = Math.ceil((run.endsAt - Date.now()) / 1000);
    player.screenText = '남은 시간 ' + Math.max(0, left);
    if (left <= 0) loseLife(player, '시간이 다 됐어요!');
  }
});

players.onJoin((player) => {
  start(player);
  player.message('물음표 상자는 머리로 치고, 적은 위에서 밟으세요. 오른쪽 끝 깃발이 도착이에요!');
});
players.onLeave((player) => runs.delete(player.id));
