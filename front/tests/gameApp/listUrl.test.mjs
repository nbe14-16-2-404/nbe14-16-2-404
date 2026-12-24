// 게임 목록의 검색어와 쪽 번호를 주소에 쓰고 읽기. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  gameAppUrlFromList,
  gameListUrl,
  readGameListParams,
} from "../../src/domain/gameApp/listUrl.ts";

const read = (url) =>
  readGameListParams(new URL(url, "http://localhost").searchParams);

test("검색어가 없거나 1쪽이면 주소에 쓰지 않는다", () => {
  assert.equal(gameListUrl(), "/game-apps");
  assert.equal(gameListUrl("", 2), "/game-apps?page=2");
  assert.equal(gameListUrl("jump", 1), "/game-apps?kw=jump");
  assert.equal(gameAppUrlFromList(7, "", 1), "/game-apps/7?from=list");
});

test("주소에 쓴 검색어와 쪽 번호를 목록과 상세에서 그대로 읽는다", () => {
  const list = { kw: "100% A&B=C #1 점프", page: 3 };

  assert.deepEqual(read(gameListUrl(list.kw, list.page)), list);
  assert.deepEqual(read(gameAppUrlFromList(7, list.kw, list.page)), list);
});

test("주소를 직접 고친 값은 서버가 받을 수 있게 맞춘다", () => {
  assert.deepEqual(read("/game-apps"), { kw: "", page: 1 });
  assert.equal(read("/game-apps?kw=%20jump%20").kw, "jump");
  assert.equal(read("/game-apps?kw=" + "a".repeat(41)).kw.length, 40);
  for (const page of ["0", "-1", "1.5", "abc", "1001", ""])
    assert.equal(read("/game-apps?page=" + page).page, 1, page);
});
