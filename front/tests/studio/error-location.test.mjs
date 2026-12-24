// 스크립트 오류 위치: 메시지에서 읽기, 에디터 주소로 넘기기. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  parseErrorLocation,
  readLocationParams,
  toLocationParams,
} from "../../public/studio/error-location.js";

test("서버가 준 오류 메시지 끝에서 파일과 줄을 읽는다", () => {
  const cases = [
    [
      "입장 중 오류: Error: 없는 모듈입니다: a (b) (상점_2-b.js:12)",
      ["입장 중 오류: Error: 없는 모듈입니다: a (b)", "상점_2-b", 12],
    ],
    ["여러 줄\n메시지 (shop.js:3)", ["여러 줄\n메시지", "shop", 3]],
    ["쓸 수 없는 이름 (server.js)", ["쓸 수 없는 이름", "server", null]],
    [
      "메모리를 너무 많이 썼습니다",
      ["메모리를 너무 많이 썼습니다", null, null],
    ],
    ["(shop.js:3) 이 중간에 있음", ["(shop.js:3) 이 중간에 있음", null, null]],
  ];
  for (const [message, expected] of cases)
    assert.deepEqual(Object.values(parseErrorLocation(message)), expected);
});

test("에디터 주소에서 파일과 줄을 읽는다", () => {
  const cases = [
    ["?game=3&file=shop&line=12", { name: "shop", line: 12 }],
    [
      `?game=3&file=${encodeURIComponent("상점_2-b")}&line=1`,
      { name: "상점_2-b", line: 1 },
    ],
    ["?game=3&file=server", { name: "server", line: null }],
  ];
  for (const [search, expected] of cases)
    assert.deepEqual(readLocationParams(search), expected, search);
});

test("에디터 주소에 붙인 파일과 줄을 그대로 다시 읽는다", () => {
  for (const location of [
    { name: "shop", line: 12 },
    { name: "상점_2-b", line: 1 },
    { name: "server", line: null },
  ]) {
    const params = new URLSearchParams({
      game: "3",
      ...toLocationParams(location),
    });
    assert.deepEqual(readLocationParams(`?${params}`), location);
  }
});

test("주소의 위치가 없거나 잘못됐으면 무시한다", () => {
  for (const search of [
    "",
    "?game=3",
    "?game=3&line=12",
    "?game=3&file=&line=12",
    "?game=3&file=shop&line=",
    "?game=3&file=shop&line=0",
    "?game=3&file=shop&line=-1",
    "?game=3&file=shop&line=1.5",
    "?game=3&file=shop&line=abc",
  ])
    assert.equal(readLocationParams(search), null, search);
});
