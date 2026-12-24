// 게임 위에 보여 주는 글자의 상태. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { hudReducer, initialHud } from "../../src/domain/play/hudState.ts";

test("화면 글자가 빈칸이나 줄바꿈뿐이면 빈 상자가 뜨지 않게 없는 것으로 본다", () => {
  const show = (text) =>
    hudReducer(
      { ...initialHud, screenText: "앞의 글자" },
      { t: "screenText", text },
    ).screenText;

  assert.equal(show(""), "");
  assert.equal(show("  \n "), "");
  assert.equal(show("0"), "0");
  assert.equal(show(" 1라운드\n"), " 1라운드\n"); // 보여 줄 글자의 빈칸은 그대로 둔다
});
