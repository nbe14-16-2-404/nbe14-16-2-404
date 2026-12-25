// 캐릭터의 이동·충돌 계산. 로블록스처럼 자기 캐릭터 물리는 각자 브라우저가 계산한다.
// 블록은 보이는 모양과 상관없이 회전이 없는 직육면체(AABB)로 보므로 충돌은 "상자끼리 겹치는가"만 보면 된다.

/** 캐릭터 상자의 반 크기 (가로 2, 키 4, 깊이 2). 서버 Room.PLAYER_HALF 와 같아야 한다 */
export const PLAYER_HALF = [1, 2, 1];
export const GRAVITY = 60;
// 처음 속도와 뛰는 힘. 서버 runtime.js 의 DEFAULT_MOVE 와 같아야 한다. 스크립트가 플레이어마다 바꿀 수 있다
export const WALK_SPEED = 16;
export const JUMP_SPEED = 22;

/** 중심이 c 이고 반 크기가 half 인 캐릭터가 블록과 겹치는지 */
export function overlaps(c, part, half = PLAYER_HALF) {
  for (let i = 0; i < 3; i++) {
    if (Math.abs(c[i] - part.position[i]) >= half[i] + part.size[i] / 2)
      return false;
  }
  return true;
}

/**
 * 캐릭터를 vel 만큼 움직이고 블록과 부딪히면 멈춘다.
 * 축(x → z → y)마다 따로 움직이고, 겹치면 그 축에서만 밀어낸다. 빠를 때 블록을 뚫지 않게 0.4 단위씩 나눠 움직인다.
 * @param {readonly number[]} half 캐릭터 상자의 반 크기. 스크립트가 캐릭터의 크기를 바꾸면 달라진다
 * @returns {boolean} 땅에 서 있는지
 */
export function moveAndCollide(pos, vel, dt, parts, lockZ, half = PLAYER_HALF) {
  const solids = parts.filter((p) => p.canCollide !== false);
  const delta = [vel[0] * dt, vel[1] * dt, lockZ ? 0 : vel[2] * dt];
  const steps = Math.max(1, Math.ceil(Math.max(...delta.map(Math.abs)) / 0.4));
  let grounded = false;
  for (let s = 0; s < steps; s++) {
    for (const axis of [0, 2, 1]) {
      const d = delta[axis] / steps;
      if (d === 0) continue;
      pos[axis] += d;
      for (const p of solids) {
        if (!overlaps(pos, p, half)) continue;
        const sign = Math.sign(d);
        pos[axis] =
          p.position[axis] - sign * (p.size[axis] / 2 + half[axis] + 1e-4);
        if (axis === 1) {
          if (d < 0) grounded = true;
          vel[1] = 0;
        }
      }
    }
  }
  // 움직이는 발판이 캐릭터를 파고들었으면 위로 올려준다
  for (const p of solids) {
    if (overlaps(pos, p, half) && pos[1] > p.position[1]) {
      pos[1] = p.position[1] + p.size[1] / 2 + half[1] + 1e-4;
      vel[1] = Math.max(vel[1], 0);
      grounded = true;
    }
  }
  if (lockZ) pos[2] = 0;
  return grounded;
}
