// 에디터의 모든 파일에서 찾기. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { searchFiles } from "../../public/studio/script-search.js";

const file = (code, name = "server") => ({ name, code });
const places = ({ results }) => results.map((r) => `${r.name}:${r.line}`);
const text = ({ before, match, after }) => before + match + after;

test("모든 파일에서 대소문자를 가리지 않고 파일, 줄 순서로 찾는다", () => {
  const files = [file("Coin\n\nx\ncoin coin"), file("a\r\nCOIN", "상점")];
  assert.deepEqual(places(searchFiles(files, "coin")), [
    "server:1",
    "server:4",
    "상점:2",
  ]);
  assert.deepEqual(searchFiles(files, "없음"), { results: [], more: false });
  assert.deepEqual(searchFiles(files, ""), { results: [], more: false });
});

test("기호도 글자 그대로 찾는다", () => {
  const symbols = "\\^$.*+?()[]{}|/-";
  assert.deepEqual(places(searchFiles([file("abc\n" + symbols)], symbols)), [
    "server:2",
  ]);
  for (const symbol of symbols)
    assert.deepEqual(
      places(searchFiles([file("abc\n" + symbol)], symbol)),
      ["server:2"],
      symbol,
    );
});

test("소문자로 바꾸면 길어지는 글자 뒤에서도 찾은 곳이 맞다", () => {
  const [found] = searchFiles([file("  İİ Coin();")], "coin").results;
  assert.deepEqual(
    [found.index, found.before, found.match, found.after],
    [5, "İİ ", "Coin", "();"],
  );
});

test("들여쓰기를 빼고, 들여쓰기까지 찾았으면 남긴다", () => {
  const find = (query) =>
    text(searchFiles([file("    coin();  ")], query).results[0]);
  assert.equal(find("coin"), "coin();");
  assert.equal(find("  coin"), "  coin();");
});

test("긴 줄은 찾은 곳 둘레만 남긴다", () => {
  const long = "a".repeat(50000) + "coin" + "b".repeat(50000);
  const [found] = searchFiles([file(long)], "coin").results;
  assert.equal(found.before, "…" + "a".repeat(30));
  assert.equal(found.match, "coin");
  assert.match(found.after, /^b+…$/);
  assert.ok(text(found).length < 210);
});

test("정한 수까지만 주고 더 있는지 알려준다", () => {
  const files = [file("a\na"), file("a", "shop")];
  assert.equal(searchFiles(files, "a", 3).more, false);
  const cut = searchFiles(files, "a", 2);
  assert.deepEqual(places(cut), ["server:1", "server:2"]);
  assert.equal(cut.more, true);
});
