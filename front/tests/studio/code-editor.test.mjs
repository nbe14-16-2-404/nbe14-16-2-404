// 스크립트 오류를 눌렀을 때 갈 위치 계산. 한 글자만 밀려도 다른 줄을 고치게 된다. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  ignoreCanceled,
  lineToOffset,
  offsetToPosition,
} from "../../public/studio/code-editor.js";

const CODE = "first\n  second\n\n   \nlast";

test("줄 번호를 그 줄의 첫 글자 위치로 바꾼다", () => {
  const cases = [
    [1, "first"],
    [2, "second"], // 들여쓰기는 건너뛴다
    [5, "last"],
  ];
  for (const [line, text] of cases) {
    const { offset, found } = lineToOffset(CODE, line);
    assert.equal(CODE.slice(offset, offset + text.length), text);
    assert.equal(found, true);
  }
});

test("그 줄에서 몇 번째 글자인지 주면 들여쓰기도 센 자리로 간다", () => {
  const cases = [
    [0, "  second"], // 0도 준 값이다. 들여쓰기 다음으로 가지 않는다
    [1, " second"],
    [5, "ond"],
  ];
  for (const [index, text] of cases) {
    const { offset } = lineToOffset(CODE, 2, index);
    assert.equal(CODE.slice(offset, offset + text.length), text);
  }
});

test("빈 줄과 공백만 있는 줄은 줄 맨 앞으로 간다", () => {
  for (const line of [3, 4])
    assert.deepEqual(offsetToPosition(CODE, lineToOffset(CODE, line).offset), {
      lineNumber: line,
      column: 1,
    });
  assert.deepEqual(lineToOffset("", 1), { offset: 0, found: true });
});

test("없는 줄이면 마지막 줄로 가고 없었다고 알린다", () => {
  const last = lineToOffset(CODE, 5).offset;
  assert.deepEqual(lineToOffset(CODE, 6), { offset: last, found: false });
});

test("글자 위치를 줄과 칸으로 바꾼다", () => {
  const cases = [
    [0, 1, 1],
    [5, 1, 6], // 첫 줄의 끝
    [6, 2, 1], // 다음 줄의 맨 앞
    [CODE.length, 5, 5],
  ];
  for (const [offset, lineNumber, column] of cases)
    assert.deepEqual(offsetToPosition(CODE, offset), { lineNumber, column });
});

test("Monaco가 작업을 취소한 것만 콘솔에 남기지 않는다", () => {
  const isIgnored = (reason) => {
    let ignored = false;
    ignoreCanceled({ reason, preventDefault: () => (ignored = true) });
    return ignored;
  };
  const error = (name, message) => Object.assign(new Error(message), { name });
  assert.ok(isIgnored(error("Canceled", "Canceled")));
  assert.ok(!isIgnored(error("Canceled", "결제 취소")));
  assert.ok(!isIgnored(new Error("Canceled")));
  assert.ok(!isIgnored(undefined));
});
