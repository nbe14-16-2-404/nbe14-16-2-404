// 사라지는 발판 오비 — 서버에서 실행되는 스크립트 (GraalJS)

// 1) 'Fade' 블록: 밟으면 0.5초 뒤 사라졌다가 3초 뒤 돌아온다
for (const part of workspace.findAll('Fade')) {
  let busy = false;
  part.onTouched(() => {
    if (busy) return;
    busy = true;
    part.color = '#ff9f43';
    after(0.5, () => { part.transparency = 0.8; part.canCollide = false; });
    after(3, () => { part.transparency = 0; part.canCollide = true; part.color = '#feca57'; busy = false; });
  });
}

// 2) 체크포인트 이용권: 게임 안에서 상품을 파는 예시
//    - 상품은 게임 주인이 PASS 코드로 등록해 둬야 한다. 없으면 판매대만 '준비 중'이 되고 게임은 그대로 돌아간다.
//    - 스크립트는 구매 창을 띄우기만 한다. 사는 것은 플레이어가 창에서 직접 누른다.
const PASS = 'CHECKPOINT';
const checkpoint = workspace.find('Checkpoint');
// 이번 판에 체크포인트를 밟은 플레이어 id. 나갔다 다시 들어오면 새 판이라 체크포인트를 다시 밟아야 한다. (이용권은 그대로 남는다)
const reached = new Set();

// 효과는 돌아갈 때마다 player.owns 로 확인한다. 그래서 예전에 산 사람도, 방금 산 사람도 똑같이 적용된다.
function sendBack(player) {
  if (player.owns(PASS) && reached.has(player.id)) {
    const [x, y, z] = checkpoint.position;
    player.teleport([x, y + 3, z]);
    player.message('용암에 닿았어요! 체크포인트에서 다시 시작해요');
  } else {
    player.respawn();
    player.message('용암에 닿았어요! 처음부터 다시~');
  }
}

checkpoint.onTouched((player) => {
  if (reached.has(player.id)) return;
  reached.add(player.id);
  player.message(player.owns(PASS)
    ? '🚩 체크포인트! 이제 떨어져도 여기서 다시 시작해요'
    : '🚩 이용권이 있으면 떨어져도 여기서 다시 시작할 수 있어요');
});

if (!market.hasProduct(PASS)) workspace.find('ShopSign').text = '체크포인트 이용권\n준비 중';

workspace.find('Shop').onTouched((player) => {
  if (!market.hasProduct(PASS)) return player.message('아직 판매를 준비하고 있어요');
  const { ok, reason } = market.prompt(player, PASS);
  if (!ok) player.message(reason);
});

players.onPurchase((player, code) => {
  if (code !== PASS) return;
  player.message(reached.has(player.id)
    ? '체크포인트 이용권을 샀어요! 이제 떨어져도 체크포인트에서 다시 시작해요'
    : '체크포인트 이용권을 샀어요! 다리 앞 파란 발판을 밟으면 거기서 다시 시작해요');
});

players.onLeave((player) => reached.delete(player.id));

// 3) 'Lava' 블록: 닿으면 되돌아간다
for (const lava of workspace.findAll('Lava')) lava.onTouched(sendBack);

// 4) 'Goal': 클리어 횟수를 DataStore 에 저장 (서버를 껐다 켜도 남는다)
workspace.find('Goal').onTouched((player) => {
  const key = 'clears:' + player.memberId; // 이름은 다른 사람과 같을 수 있어 회원 번호로 저장한다
  const clears = (datastore.get(key) || 0) + 1;
  player.setStat('클리어', clears);
  broadcast('🎉 ' + player.name + ' 님 골인! (누적 ' + clears + '회)');
  reached.delete(player.id); // 새 판은 처음부터
  player.respawn();
  // 저장은 맨 뒤에 한다. 키 개수 한도(1,000개) 등으로 실패하면 여기서 멈추고 오류 목록에 남지만, 위의 일은 이미 끝나 게임은 이어진다
  datastore.set(key, clears);
});

players.onJoin((player) => {
  player.setStat('클리어', datastore.get('clears:' + player.memberId) || 0);
  player.message('노란 발판은 밟으면 사라져요. 초록 골까지 가 보세요!');
});
