// 에디터의 모듈 이름 규칙. 서버(ScriptModule)와 같아야 저장할 때 400이 나지 않는다. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { checkModuleName } from "../../public/studio/script-files.js";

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
