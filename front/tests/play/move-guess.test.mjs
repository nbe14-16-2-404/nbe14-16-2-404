// 다른 플레이어가 걷는지, 공중에 있는지 짐작하는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { MoveGuess } from "../../src/domain/play/moveGuess.ts";
import { Follower } from "../../src/domain/play/partMotion.ts";

const DT = 1 / 60;

/** 초마다 velocity 만큼 움직이는 사람을 한 프레임씩 본다 */
function watch() {
  const guess = new MoveGuess();
  let now = 0;
  return (velocity, isRiding = false) => {
    now += DT * 1000;
    const moved = velocity.map((v) => v * DT);
    return guess.guess(moved, isRiding, DT, now);
  };
}

test("수평으로 움직이면 그 속도로 걷는다", () => {
  const { speed, grounded } = watch()([12, 0, 16]);
  assert.ok(Math.abs(speed - 20) < 1e-9);
  assert.equal(grounded, true);
});

test("점프 꼭대기에서 느려져도 공중이고, 착지하면 곧 땅에 있다", () => {
  const see = watch();
  // 22칸/초로 뛰어 중력(60)으로 떨어진다
  for (let v = 22; v > -22; v -= 60 * DT)
    assert.equal(see([0, v, 0]).grounded, false, `속도 ${v}`);

  let frames = 0;
  while (!see([0, 0, 0]).grounded) assert.ok(++frames < 30);
  assert.deepEqual(see([0, 0, 0]), { speed: 0, grounded: true });
});

test("프레임 간격이 0이어도 숫자가 깨지지 않는다", () => {
  assert.equal(new MoveGuess().guess([0, 0, 0], false, 0, 0).speed, 0);
});

// 옆으로 가는 발판에서는 걷는 것처럼, 빠른 승강 발판에서는 점프하는 것처럼 보이던 문제
for (const [name, axis] of [
  ["옆으로 가는", 0],
  ["오르내리는", 1],
])
  test(`${name} 발판에 가만히 서 있으면 걷지도 뛰지도 않는다`, () => {
    const lift = { id: "lift", position: [0, 0, 0], size: [8, 1, 8] };
    const parts = new Map([["lift", lift]]);
    const other = new Follower([0, 2.5, 0]);
    const guess = new MoveGuess();
    other.receive([0, 2.5, 0], { id: "lift", o: [0, 2.5, 0] });
    for (let i = 0; i < 60; i++) {
      lift.position = [0, 0, 0];
      lift.position[axis] = i * 0.2; // 12칸/초
      const moved = other.advance(parts, 0.2);
      const now = i * DT * 1000;
      const { speed, grounded } = guess.guess(moved, other.isRiding, DT, now);
      assert.ok(speed < 1e-6, `${i}: ${speed}`);
      assert.equal(grounded, true);
    }
    assert.ok(other.pos[axis] > 11); // 발판과 함께 옮겨 갔다
  });
