// 말풍선에 넣을 글의 줄을 나누고, 말풍선을 띄우고 지우는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { wrapText } from "../../public/studio/avatar.js";
import { Bubbles } from "../../src/domain/play/bubbles.ts";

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

test("코드 여러 개로 된 이모지는 줄 끝과 … 앞에서 쪼개지 않는다", () => {
  for (const emoji of ["🇰🇷", "👍🏽", "👨‍👩‍👧"]) {
    const lines = wrap(emoji.repeat(12));
    assert.equal(lines.length, 3);
    for (const line of lines)
      assert.equal(line.replaceAll(emoji, "").replace("…", ""), "", line);
  }
});

/** 띄우고 지운 것을 차례로 적는다 */
function record() {
  const bubbles = new Bubbles();
  const log = [];
  const say = (id, text, now) =>
    bubbles.show(id, now, () => {
      log.push(`+${text}`);
      return () => log.push(`-${text}`);
    });
  return { bubbles, log, say };
}

test("말풍선은 6초 뒤에 한 번만 지운다", () => {
  const { bubbles, log, say } = record();
  say("a", "안녕", 1000);
  bubbles.expire(6999);
  assert.deepEqual(log, ["+안녕"]);
  bubbles.expire(7000);
  bubbles.expire(7016);
  assert.deepEqual(log, ["+안녕", "-안녕"]);
});

test("다시 말하면 앞의 것을 지우고 6초를 새로 센다. 다른 사람의 것은 그대로다", () => {
  const { bubbles, log, say } = record();
  say("a", "하나", 0);
  say("b", "둘", 1000);
  say("a", "셋", 5000);
  assert.deepEqual(log, ["+하나", "+둘", "-하나", "+셋"]);
  bubbles.expire(7000);
  assert.deepEqual(log.slice(4), ["-둘"]);
  bubbles.expire(11000);
  assert.deepEqual(log.slice(5), ["-셋"]);
});

test("말풍선이 뜬 채 나가면 바로 지우고, 나중에 또 지우지 않는다", () => {
  const { bubbles, log, say } = record();
  say("a", "잘 가", 0);
  bubbles.hide("a");
  bubbles.hide("a");
  bubbles.expire(6000);
  assert.deepEqual(log, ["+잘 가", "-잘 가"]);
});
