// 화살표 키로 블록을 옮기는 계산. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { moveAll } from "../../public/studio/multi-edit.js";
import {
  dragDelta,
  dragSize,
  dragSizeByAxis,
  dragSizeEvenly,
  nudgeDelta,
  readStep,
} from "../../public/studio/nudge.js";

const nudge = (key, right = [1, 0, 0], options = {}) =>
  nudgeDelta(key, {
    dimension: "3d",
    right,
    step: 0.5,
    isBig: false,
    ...options,
  });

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

test("3D 높이는 PageUp/PageDown 이고, Shift 를 누르면 간격의 10배씩 옮긴다", () => {
  assert.deepEqual(nudge("PageUp"), [0, 0.5, 0]);
  assert.deepEqual(nudge("PageDown"), [0, -0.5, 0]);
  assert.deepEqual(nudge("PageUp", [1, 0, 0], { isBig: true }), [0, 5, 0]);
  const options = { step: 0.1, isBig: true };
  assert.deepEqual(nudge("PageUp", [1, 0, 0], options), [0, 1, 0]);
});

test("옮기는 키가 아니면 null 이다", () => {
  for (const key of ["a", "Home", "Enter"]) assert.equal(nudge(key), null, key);
});

test("간격 0.1로 여러 번 옮겨도 소수 오차가 남지 않는다", () => {
  const part = { position: [0, 0.25, 0] };
  const delta = nudge("ArrowRight", [1, 0, 0], { step: 0.1 });
  for (let i = 0; i < 3; i++) moveAll([part], delta);
  assert.deepEqual(part.position, [0.3, 0.25, 0]);
  assert.equal(dragDelta([0], [0.31], 0.1)[0], 0.3);
});

test("손잡이로 끌면 간격의 배수가 아닌 자리에서도 튀지 않고 간격만큼씩 옮긴다", () => {
  const move = (x) => 3 + dragDelta([3], [x], 5)[0];
  assert.deepEqual([3.1, 5.4, 5.6, 0.4].map(move), [3, 3, 8, -2]);
});

test("크기는 처음 크기에서 간격만큼씩 바뀌고 0.1보다 작아지기 전에 멈춘다", () => {
  assert.deepEqual(dragSize([1, 4, 0.1], [1.2, 9, 0.1], 5), [1, 9, 0.1]);
  assert.deepEqual(dragSize([4, 1, 0.3], [-3, 0, 0.3], 0.5), [0.5, 0.5, 0.3]);
  assert.deepEqual(dragSize([0.3, 1, 4], [0, 0, 0], 0.1), [0.1, 0.1, 0.1]);
});

test("크기 손잡이의 가운데를 끌면 끈 거리만큼 같은 비율로 바뀌고 최소 크기에서 멈춘다", () => {
  assert.deepEqual(dragSizeEvenly([4, 2, 4], 0, 0.5), [4, 2, 4]);
  assert.deepEqual(dragSizeEvenly([4, 2, 4], 2, 0.5), [8, 4, 8]);
  assert.deepEqual(dragSizeEvenly([4, 2, 4], -1, 0.5), [2, 1, 2]);
  assert.deepEqual(dragSizeEvenly([4, 2, 4], -100, 0.5), [0.5, 0.25, 0.5]);
  assert.deepEqual(dragSizeEvenly([4, 0.2, 4], -100, 0.5), [0.5, 0.1, 0.5]);
});

test("크기 손잡이의 가운데는 간격이 얇은 변보다 커도 비율을 지킨다", () => {
  assert.deepEqual(dragSizeEvenly([4, 1, 4], 2, 5), [9, 2.25, 9]);
  assert.deepEqual(dragSizeEvenly([4, 1, 4], 1, 5), [4, 1, 4]); // 한 칸의 반보다 적게 끌면 그대로
  assert.deepEqual(dragSizeEvenly([3, 1, 2], 0.25, 0.5), [3.5, 1.17, 2.33]);
});

test("한 축이나 두 축의 크기 손잡이는 중심 가까이를 잡아도 끈 거리만큼만 바뀐다", () => {
  const size = (axis, start, end) =>
    dragSizeByAxis([4, 2, 4], axis, start, end, 0.5);
  assert.deepEqual(size("X", [0.01, 0, 0], [1.01, 9, 9]), [6, 2, 4]);
  assert.deepEqual(size("X", [-3, 0, 0], [-4, 0, 0]), [6, 2, 4]); // 왼쪽 손잡이는 왼쪽으로 끌면 커진다
  assert.deepEqual(size("XY", [0.1, 0.1, 0], [-0.9, 1.1, 0]), [2, 4, 4]);
});

test("기억해 둔 간격이 고를 수 없는 값이면 0.5로 본다", () => {
  for (const saved of [null, "", "abc", "0", "-1", "2"])
    assert.equal(readStep(saved), 0.5, String(saved));
  assert.equal(readStep("0.1"), 0.1);
});

test("크기는 최대 크기를 넘기 전에 간격에 맞는 값에서 멈춘다", () => {
  assert.deepEqual(dragSize([1998, 4, 1], [5000, 4, 1], 0.5), [2000, 4, 1]);
  assert.deepEqual(dragSize([1998, 4, 1], [5000, 4, 1], 5), [1998, 4, 1]);
  assert.deepEqual(dragSizeEvenly([1000, 100, 1], 9999, 1), [2000, 200, 2]);
});
