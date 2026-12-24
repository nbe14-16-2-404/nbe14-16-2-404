// 내 캐릭터의 이동 계산(myMovement.ts). 실행: pnpm test
import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import { test } from "node:test";

// Node는 확장자 없는 import를 모른다
registerHooks({
  resolve: (specifier, context, nextResolve) =>
    nextResolve(
      /^\.\.?\//.test(specifier) && !/\.\w+$/.test(specifier)
        ? `${specifier}.ts`
        : specifier,
      context,
    ),
});
const { resize, startMovement, step, teleport } =
  await import("../../src/domain/play/myMovement.ts");

const block = (position, size) => ({ id: "b", position, size, color: "#fff" });
const FLOOR = block([0, -1, 0], [200, 2, 200]); // 윗면 0. 캐릭터의 중심은 2
const DT = 1 / 60;

/** 바닥에 선 캐릭터 */
function standing() {
  const me = startMovement([0, 2, 0]);
  run(me, 1);
  assert.equal(me.grounded, true);
  return me;
}

/** 키를 누른 채 여러 프레임을 움직이고, 가장 높이 올라간 자리를 준다 */
function run(me, frames, { keys = [], camYaw = 0, is2d = false } = {}) {
  let top = -Infinity;
  for (let i = 0; i < frames; i++) {
    step(me, new Set(keys), camYaw, [FLOOR], is2d, DT);
    top = Math.max(top, me.pos[1]);
  }
  return top;
}

const near = (actual, expected, message) =>
  assert.ok(Math.abs(actual - expected) < 0.01, `${message}: ${actual}`);

test("2D에서는 옆으로만 걷고, 가는 쪽을 본다", () => {
  const me = standing();
  run(me, 60, { keys: ["KeyD", "KeyW"], is2d: true });
  near(me.pos[0], 16, "1초 동안 간 거리");
  assert.equal(me.pos[2], 0);
  near(me.yaw, -Math.PI / 2, "보는 방향");
});

test("3D에서는 카메라가 보는 쪽이 앞이고, 비스듬히 걸어도 빨라지지 않는다", () => {
  const ahead = standing();
  run(ahead, 60, { keys: ["ArrowUp"], camYaw: Math.PI / 2 });
  near(ahead.pos[0], -16, "카메라가 보는 -x 쪽");
  near(ahead.pos[2], 0, "옆");

  const diagonal = standing();
  run(diagonal, 60, { keys: ["KeyW", "KeyD"] });
  near(Math.hypot(diagonal.pos[0], diagonal.pos[2]), 16, "비스듬히 간 거리");
});

test("반대쪽 키를 함께 누르면 움직이지 않는다", () => {
  const me = standing();
  run(me, 30, { keys: ["KeyA", "KeyD", "KeyW", "KeyS"] });
  assert.deepEqual([me.pos[0], me.pos[2]], [0, 0]);
});

test("Space를 일찍 떼면 variableJump일 때만 낮게 뛴다", () => {
  const topOf = (variableJump, held) => {
    const me = standing();
    me.variableJump = variableJump;
    return Math.max(run(me, held, { keys: ["Space"] }), run(me, 60));
  };
  near(topOf(false, 2), topOf(false, 20), "처음 설정에서는 같다");
  near(topOf(true, 30), topOf(false, 30), "끝까지 누르면 같다");
  assert.ok(topOf(true, 2) < topOf(true, 30) - 1);
});

test("튕기면 땅에서 Space를 누르고 있어도, 짧은 점프여도 그 힘으로 한 번만 오른다", () => {
  const topOf = (keys) => {
    const me = standing();
    me.variableJump = true;
    run(me, 1, { keys: ["Space"] }); // 뛰는 도중에 튕긴다
    me.launch = 40;
    return run(me, 60, { keys });
  };
  near(topOf(["Space"]), topOf([]), "Space와 상관없다");
  // 40의 힘으로 오르는 높이는 13쯤이다
  assert.ok(topOf([]) > 14 && topOf([]) < 17, `${topOf([])}`);
});

test("순간이동하면 속도와 튕김을 버리고, 커진 몸이 들어갈 수 없는 자리면 처음 크기로 놓는다", () => {
  const me = standing();
  me.vel = [5, 30, 0];
  me.launch = 40;
  me.scale = me.bodyScale = 2;
  teleport(me, [50, 10, 0], [FLOOR]);
  assert.deepEqual([me.pos, me.vel, me.launch], [[50, 10, 0], [0, 0, 0], 0]);
  assert.equal(me.bodyScale, 2);

  teleport(me, [0, 2, 0], [FLOOR, block([0, 5, 0], [10, 1, 10])]);
  assert.equal(me.bodyScale, 1);
  assert.equal(me.scale, 2); // 자리가 나면 다시 커진다
});

test("커질 자리가 없으면 기다렸다가, 자리가 나면 발을 그대로 두고 커진다", () => {
  const me = standing();
  me.scale = 2;
  const before = [...me.pos];
  resize(me, [FLOOR, block([0, 5, 0], [10, 1, 10])], false);
  assert.deepEqual([me.pos, me.bodyScale], [before, 1]);

  resize(me, [FLOOR], false);
  assert.equal(me.bodyScale, 2);
  near(me.pos[1], before[1] + 2, "중심의 높이");
});
