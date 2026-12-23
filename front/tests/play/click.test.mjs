// 플레이 화면에서 블록 클릭을 가리는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { ClickGesture, canReach } from "../../src/domain/play/click.ts";

test("왼쪽 버튼을 거의 움직이지 않고 뗐을 때만 클릭이다", () => {
  const gesture = new ClickGesture();
  const press = (button, ...moves) => {
    gesture.down(button);
    for (const [dx, dy] of moves) gesture.move(dx, dy);
    return gesture.up();
  };

  assert.equal(press(0), true);
  assert.equal(press(0, [2, 0], [0, 2]), true);
  // 시점을 돌린 것. 제자리로 돌아와도 클릭이 아니다
  assert.equal(press(0, [30, 0], [-30, 0]), false);
  assert.equal(press(2), false);
  // 다른 곳(버튼 등)에서 누르고 화면 위에서 뗐다
  assert.equal(gesture.up(), false);
});

test("거리는 블록의 중심이 아니라 표면까지 잰다", () => {
  const part = { position: [0, 0, 0], size: [20, 2, 2] };

  assert.equal(canReach([0, 0, 0], part), true);
  assert.equal(canReach([42, 0, 0], part), true);
  assert.equal(canReach([42.1, 0, 0], part), false);
  assert.equal(canReach([0, 33, 0], part), true);
  assert.equal(canReach([0, 33.1, 0], part), false);
});
