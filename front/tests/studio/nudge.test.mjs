// 화살표 키로 블록을 옮기는 계산. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { nudgeDelta } from "../../public/studio/nudge.js";

const nudge = (key, right = [1, 0, 0], options = {}) =>
  nudgeDelta(key, { dimension: "3d", right, isBig: false, ...options });

test("2D: ←→ 는 x, ↑↓ 는 y 로 0.5씩 옮긴다. 높이 키는 쓰지 않는다", () => {
  const move = (key) => nudge(key, [1, 0, 0], { dimension: "2d" });
  assert.deepEqual(move("ArrowRight"), [0.5, 0, 0]);
  assert.deepEqual(move("ArrowLeft"), [-0.5, 0, 0]);
  assert.deepEqual(move("ArrowUp"), [0, 0.5, 0]);
  assert.deepEqual(move("ArrowDown"), [0, -0.5, 0]);
  assert.equal(move("PageUp"), null);
});

test("3D: 카메라를 돌려도 화면에서 누른 쪽으로 옮긴다", () => {
  // 카메라의 오른쪽 → [→ 를 눌렀을 때, ↑(화면 안쪽)를 눌렀을 때]
  for (const [right, onRight, onUp] of [
    [
      [1, 0, 0],
      [0.5, 0, 0],
      [0, 0, -0.5],
    ], // -z 를 볼 때
    [
      [0, 0, 1],
      [0, 0, 0.5],
      [0.5, 0, 0],
    ], // +x 를 볼 때
    [
      [-1, 0, 0],
      [-0.5, 0, 0],
      [0, 0, 0.5],
    ], // +z 를 볼 때
    [
      [0, 0, -1],
      [0, 0, -0.5],
      [-0.5, 0, 0],
    ], // -x 를 볼 때
    [
      [0.86, 0, -0.51],
      [0.5, 0, 0],
      [0, 0, -0.5],
    ], // 비스듬하면 가까운 축
  ]) {
    assert.deepEqual(nudge("ArrowRight", right), onRight);
    assert.deepEqual(nudge("ArrowUp", right), onUp);
    const back = (delta) => delta.map((v) => (v ? -v : 0));
    assert.deepEqual(nudge("ArrowLeft", right), back(onRight));
    assert.deepEqual(nudge("ArrowDown", right), back(onUp));
  }
});

test("3D 높이는 PageUp/PageDown 이고, Shift 를 누르면 5씩 옮긴다", () => {
  assert.deepEqual(nudge("PageUp"), [0, 0.5, 0]);
  assert.deepEqual(nudge("PageDown"), [0, -0.5, 0]);
  assert.deepEqual(nudge("PageUp", [1, 0, 0], { isBig: true }), [0, 5, 0]);
});

test("옮기는 키가 아니면 null 이다", () => {
  for (const key of ["a", "Home", "Enter"]) assert.equal(nudge(key), null, key);
});
