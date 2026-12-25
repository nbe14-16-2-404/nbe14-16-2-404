// 내 캐릭터의 이동 계산(myMovement.ts). 메시지를 받아 움직이는 것은 play-session.test.mjs에서 본다. 실행: pnpm test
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
const { startMovement, stepMe, teleport } =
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
    stepMe(me, new Set(keys), camYaw, [FLOOR], is2d, DT);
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

test("낮게 뛰는 도중에 튕기면, Space를 떼고 있어도 그 힘대로 오른다", () => {
  const topOf = (keys) => {
    const me = standing();
    me.variableJump = true;
    run(me, 1, { keys: ["Space"] });
    me.launch = 40;
    return run(me, 60, { keys });
  };
  near(topOf([]), topOf(["Space"]), "Space와 상관없다");
});

test("커진 몸이 들어갈 수 있는 자리로 순간이동하면 커진 크기를 유지한다", () => {
  const me = standing();
  me.scale = me.bodyScale = 2;
  teleport(me, [50, 10, 0], [FLOOR]);
  assert.equal(me.bodyScale, 2);
});
