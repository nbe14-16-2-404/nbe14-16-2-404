// 누른 키가 어떤 단축키인지 가리는 부분. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  historyShortcut,
  isFocusKey,
  isSelectAll,
} from "../../public/studio/shortcuts.js";

const ctrl = { ctrlKey: true };
const cmd = { metaKey: true };
const shift = { shiftKey: true };

test("되돌리기와 다시 실행 단축키를 가린다. Cmd+Y 는 브라우저의 단축키라 뺀다", () => {
  const cases = [
    [{ key: "z", ...ctrl }, "undo"],
    [{ key: "z", ...cmd }, "undo"],
    [{ key: "Z", ...cmd, ...shift }, "redo"],
    [{ key: "y", ...ctrl }, "redo"],
    [{ key: "y", ...cmd }, null],
    [{ key: "z" }, null],
    [{ key: "z", ...ctrl, altKey: true }, null],
  ];
  for (const [event, expected] of cases)
    assert.equal(historyShortcut(event), expected, JSON.stringify(event));
});

test("한글 입력 상태에서는 자판 위치로 알아본다", () => {
  assert.equal(historyShortcut({ key: "ㅋ", code: "KeyZ", ...ctrl }), "undo");
  assert.equal(isSelectAll({ key: "ㅁ", code: "KeyA", ...ctrl }), true);
  assert.equal(isFocusKey({ key: "ㄹ", code: "KeyF" }), true);
});

test("영문 자판의 배열이 다르면 자판 위치가 아니라 글자를 따른다", () => {
  // 프랑스어 자판에서는 A 자리(KeyQ)와 Q 자리(KeyA)가 바뀌어 있다
  assert.equal(isSelectAll({ key: "a", code: "KeyQ", ...ctrl }), true);
  assert.equal(isSelectAll({ key: "q", code: "KeyA", ...ctrl }), false);
});

test("모두 고르기는 Ctrl 이나 Cmd 만, F 는 다른 키 없이 눌러야 한다", () => {
  assert.equal(isSelectAll({ key: "a" }), false);
  assert.equal(isSelectAll({ key: "a", ...ctrl, ...shift }), false);
  assert.equal(isFocusKey({ key: "f", ...ctrl }), false);
});
