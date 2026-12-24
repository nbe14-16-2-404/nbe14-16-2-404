// 말풍선에 넣을 글의 줄을 나누는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { wrapText } from "../../public/studio/engine.js";

const wrap = (text) => wrapText(text, 3, (line) => [...line].length <= 5);

test("띄어쓰기에서 줄을 바꾸고, 긴 단어는 글자에서 나눈다", () => {
  assert.deepEqual(wrap("사과"), ["사과"]);
  assert.deepEqual(wrap("나는 사과 좋아"), ["나는 사과", "좋아"]);
  assert.deepEqual(wrap("가나다라마바사"), ["가나다라마", "바사"]);
});

test("넘치는 줄은 …로 줄이고, 이모지를 반으로 자르지 않는다", () => {
  assert.deepEqual(wrap("가".repeat(20)), [
    "가가가가가",
    "가가가가가",
    "가가가가…",
  ]);
  assert.deepEqual(wrap("😀".repeat(20))[2], "😀😀😀😀…");
  // 띄어쓰기에 걸친 긴 글도 줄 끝에 빈칸이 남지 않는다
  for (const line of wrap("가나 다라 마바 사아 자차"))
    assert.equal(line, line.trim());
});
