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

test("질문은 새 질문으로 바뀌고, null이 오거나 다시 연결하면 사라진다", () => {
  const ask = (state, question) =>
    hudReducer(state, { t: "question", question });
  const first = ask(initialHud, { id: 1, text: "?", choices: ["O"] });
  const second = ask(first, { id: 2, text: "!", choices: ["X"] });

  assert.equal(second.question.id, 2);
  assert.equal(ask(second, null).question, null);
  assert.equal(hudReducer(second, { t: "reconnect" }).question, null);
});
