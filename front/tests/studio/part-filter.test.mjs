// 탐색기에서 이름으로 블록을 거르는 부분. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  filterByName,
  filterNote,
  selectAllTargets,
} from "../../public/studio/part-filter.js";

const parts = ["Door", "빨간 문", "door 2", "a.b"].map((name, i) => ({
  id: `p${i}`,
  name,
}));
const names = (query) => filterByName(parts, query).map((part) => part.name);

test("이름에 글자가 들어간 블록만 순서대로 남긴다. 대소문자와 앞뒤 빈칸은 무시한다", () => {
  assert.deepEqual(names(" DOOR "), ["Door", "door 2"]);
  assert.deepEqual(names("문"), ["빨간 문"]);
  assert.deepEqual(names("."), ["a.b"]); // 기호도 글자 그대로 찾는다
  assert.deepEqual(names("없는 이름"), []);
});

test("빈칸뿐이면 모두 남긴다", () => {
  assert.equal(names("").length, parts.length);
  assert.equal(names("  ").length, parts.length);
});

test("골랐지만 목록에 안 보이는 블록의 수를 알린다", () => {
  const shown = filterByName(parts, "door");
  assert.equal(filterNote(shown, new Set(["p0"])), "");
  assert.match(filterNote(shown, new Set(["p0", "p1", "p3"])), /2개/);
});

test("맞는 블록이 없으면 알린다", () => {
  assert.equal(filterNote([], new Set()), "맞는 블록이 없습니다.");
  assert.match(filterNote([], new Set(["p1"])), /없습니다.*1개/);
});

test("모두 고르기는 목록에 보이는 블록만 고르고, 탐색기가 없으면 거르는 중이어도 모두 고른다", () => {
  const targets = (query, isTreeHidden) =>
    selectAllTargets(parts, { query, isTreeHidden }).map((part) => part.id);

  assert.deepEqual(targets("door", false), ["p0", "p2"]);
  assert.deepEqual(targets("door", true), ["p0", "p1", "p2", "p3"]);
  assert.deepEqual(targets("", false), ["p0", "p1", "p2", "p3"]);
});

test("모두 고르기는 잠긴 블록을 뺀다", () => {
  const [door, ...others] = parts;
  assert.deepEqual(
    selectAllTargets([{ ...door, locked: true }, ...others], {
      query: "door",
      isTreeHidden: false,
    }),
    [parts[2]],
  );
});
