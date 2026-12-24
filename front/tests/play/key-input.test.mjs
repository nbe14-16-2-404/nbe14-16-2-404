// 플레이 화면에서 스크립트에 보낼 키를 가리는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { keyToSend } from "../../src/domain/play/keyInput.ts";

test("스크립트가 받는 키만 자판의 자리로 가려 보낸다", () => {
  const send = (code, repeat = false) =>
    // 한글 입력 상태의 E
    keyToSend({ code, key: "ㄷ", repeat }, new Set(["E", "1"]));

  assert.equal(send("KeyE"), "E");
  assert.equal(send("Digit1"), "1");
  assert.equal(send("KeyF"), null);
  for (const code of ["Numpad1", "Space", "E", ""])
    assert.equal(send(code), null);
  // 누르고 있으면 브라우저가 keydown을 되풀이해서 보낸다
  assert.equal(send("KeyE", true), null);
});
