// 캐릭터가 커질 때 블록에 끼지 않는 자리를 찾는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import { test } from "node:test";

registerHooks({
  resolve: (specifier, context, nextResolve) => {
    const needsTs = /^\.\.?\//.test(specifier) && !/\.\w+$/.test(specifier);
    return nextResolve(needsTs ? `${specifier}.ts` : specifier, context);
  },
});
const { placeResized } = await import("../../src/domain/play/playerSize.ts");

const block = (position, size, canCollide) => ({ position, size, canCollide });
const FLOOR = block([0, -0.5, 0], [100, 1, 100]);
// 벽에 붙어 선 자리. 충돌 계산은 0.0001만큼 띄운다
const wallAt = (x) => block([x, 5, 0], [1, 10, 100]);
const grow = (parts, lockZ = true, pos = [0, 2.0001, 0]) =>
  placeResized(pos, 1, 2, [FLOOR, ...parts], lockZ);

test("옆이 막히면 막히지 않은 쪽으로 커진 만큼만 비켜선다", () => {
  assert.deepEqual(grow([]), [0, 4.0001, 0]);
  assert.deepEqual(grow([wallAt(-1.5001)]), [1, 4.0001, 0]);
  assert.deepEqual(grow([wallAt(1.5001)]), [-1, 4.0001, 0]);
  const back = block([0, 5, -1.5001], [100, 10, 1]);
  assert.deepEqual(grow([back], false), [0, 4.0001, 1]);
});

test("양옆이나 위가 막혀 자리가 없으면 null이고, 통과하는 블록은 막지 않는다", () => {
  assert.equal(grow([wallAt(-1.5001), wallAt(1.5001)]), null);
  assert.equal(grow([block([0, 6, 0], [100, 1, 100])]), null);
  assert.ok(grow([block([0, 6, 0], [100, 1, 100], false)]));
});

test("작아질 때는 늘 발을 그대로 두고 작아진다", () => {
  assert.deepEqual(
    placeResized([0, 4, 0], 2, 1, [FLOOR, wallAt(0)], true),
    [0, 2, 0],
  );
});
