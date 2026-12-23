// 에디터의 모듈 이름 규칙. 서버(ScriptModule)와 같아야 저장할 때 400이 나지 않는다. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  checkModuleName,
  parseErrorLocation,
} from "../../public/studio/script-files.js";

test("글자, 숫자, _, - 로 40자까지 쓸 수 있다", () => {
  for (const name of ["shop", "상점", "shop_2-b", "a".repeat(40)])
    assert.equal(checkModuleName(name, []), null, name);
  for (const name of ["", "a b", "a.b", "a/b", "'", "a".repeat(41)])
    assert.notEqual(checkModuleName(name, []), null, name);
});

test("플랫폼이 쓰는 이름과 이미 있는 이름은 대소문자가 달라도 쓸 수 없다", () => {
  for (const name of ["server", "Runtime", "SHOP"])
    assert.notEqual(checkModuleName(name, ["shop"]), null, name);
});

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
