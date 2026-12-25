// 에디터 되돌리기의 기록 부분. 실행: pnpm test
import assert from "node:assert/strict";
import { beforeEach, mock, test } from "node:test";

import { MapHistory } from "../../public/studio/history.js";

const part = (id, x = 0) => ({
  id,
  name: id,
  position: [x, 0, 0],
  size: [1, 1, 1],
  color: "#ffffff",
});

/** 끝까지 되돌리며 지나간 x 위치들 */
function undoAll(history) {
  const xs = [];
  while (history.canUndo) xs.push(history.undo().changed[0].position[0]);
  return xs;
}

let history;
beforeEach(() => {
  mock.timers.reset();
  mock.timers.enable({ apis: ["Date"] });
  history = new MapHistory("3d", [part("a")]);
});

test("바뀐 것이 없으면 기록하지 않는다. 기본값이 채워지기만 한 것도 같게 본다", () => {
  history.record("3d", [part("a")]);
  history.record("3d", [
    { ...part("a"), text: "", canCollide: true, locked: false },
  ]);
  assert.equal(history.canUndo, false);
  assert.equal(history.undo(), null);
});

test("되돌리고 다시 실행한다", () => {
  history.record("3d", [part("a", 1)]);
  assert.equal(history.undo().changed[0].position[0], 0);
  assert.equal(history.redo().changed[0].position[0], 1);
  assert.equal(history.canRedo, false);
});

test("잠근 것도 되돌린다", () => {
  history.record("3d", [{ ...part("a"), locked: true }]);
  assert.equal(history.undo().changed[0].locked, false);
  assert.equal(history.redo().changed[0].locked, true);
});

test("그리는 순서도 되돌린다. 값이 없던 블록에 0이 채워진 것은 편집이 아니다", () => {
  history.record("3d", [{ ...part("a"), layer: 0 }]);
  assert.equal(history.canUndo, false);
  history.record("3d", [{ ...part("a"), layer: 2 }]);
  assert.equal(history.undo().changed[0].layer, 0);
  assert.equal(history.redo().changed[0].layer, 2);
});

test("되돌린 뒤 새로 편집하면 다시 실행할 것이 사라진다", () => {
  history.record("3d", [part("a", 1)]);
  history.undo();
  history.record("3d", [part("a", 2)]);
  assert.equal(history.canRedo, false);
  assert.deepEqual(undoAll(history), [0]);
});

test("삭제를 되돌리면 그 블록만 다시 그리고, 순서는 원래대로다", () => {
  history = new MapHistory("3d", [part("a"), part("b"), part("c")]);
  history.record("3d", [part("a"), part("c")]);

  const undone = history.undo();
  assert.deepEqual(undone.ids, ["a", "b", "c"]);
  assert.deepEqual(
    undone.changed.map((p) => p.id),
    ["b"],
  );
  assert.deepEqual(history.redo().removed, ["b"]);
});

test("2D/3D 전환도 되돌린다", () => {
  history.record("2d", [part("a")]);
  assert.equal(history.undo().dimension, "3d");
});

test("배경색도 되돌리고, 색만 바뀌면 블록은 다시 그리지 않는다", () => {
  history = new MapHistory("3d", [part("a")], "#bfe3ff");
  history.record("3d", [part("a")], null, "#bfe3ff");
  assert.equal(history.canUndo, false);
  history.record("3d", [part("a")], null, "#101030");
  const undone = history.undo();
  assert.equal(undone.skyColor, "#bfe3ff");
  assert.deepEqual(undone.changed, []);
  assert.equal(history.redo().skyColor, "#101030");
});

test("같은 칸을 1초 안에 이어서 바꾸면 한 단계로 묶고, 앞의 기록은 남는다", () => {
  history.record("3d", [part("a", 1)]);
  for (let x = 2; x <= 300; x++) {
    mock.timers.tick(30);
    history.record("3d", [part("a", x)], "a.px");
  }
  assert.deepEqual(undoAll(history), [1, 0]);
});

test("1초가 지났거나, 다른 칸이거나, 사이에 다른 편집·되돌리기가 있으면 묶지 않는다", () => {
  history.record("3d", [part("a", 1)], "a.px");
  mock.timers.tick(1000);
  history.record("3d", [part("a", 2)], "a.px");
  history.record("3d", [part("a", 3)], "a.py");
  history.record("3d", [part("a", 4)]);
  history.record("3d", [part("a", 5)], "a.py");
  history.undo();
  history.redo();
  history.record("3d", [part("a", 6)], "a.py");
  assert.deepEqual(undoAll(history), [5, 4, 3, 2, 1, 0]);
});

test("이어서 바꾸다 처음 값으로 돌아오면 그 단계를 없앤다", () => {
  history.record("3d", [part("a", 1)], "a.px");
  history.record("3d", [part("a", 0)], "a.px");
  assert.equal(history.canUndo, false);
  assert.equal(history.canRedo, false);
});

test("100단계를 넘으면 가장 오래된 것부터 버린다", () => {
  for (let x = 1; x <= 150; x++) history.record("3d", [part("a", x)]);
  const xs = undoAll(history);
  assert.equal(xs.length, 100);
  assert.equal(xs.at(-1), 50);
});
