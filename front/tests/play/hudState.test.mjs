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
  const close = (id) => hudReducer(second, { t: "closeQuestion", id });
  assert.equal(close(2).question, null);
  assert.equal(close(1).question.id, 2); // 앞 질문에 답하는 사이 온 새 질문은 남는다
  assert.equal(hudReducer(second, { t: "reconnect" }).question, null);
});

test("키 설명은 바뀐 tick에서 통째로 바꾸고, 다시 연결하면 새 방의 것만 보인다", () => {
  const open = [{ key: "E", label: "문 열기" }];
  const close = [{ key: "E", label: "문 닫기" }];
  const init = { t: "init", you: "1", title: "방", dimension: "3d" };

  let hud = hudReducer(initialHud, { ...init, keyLabels: open });
  assert.deepEqual(hud.keyLabels, open);
  assert.equal(hudReducer(hud, { t: "tick", players: [] }), hud);
  hud = hudReducer(hud, { t: "tick", players: [], keyLabels: close });
  assert.deepEqual(hud.keyLabels, close);

  hud = hudReducer(hud, { t: "reconnect" });
  assert.deepEqual(hud.keyLabels, []);
  // 옛 백엔드는 keyLabels를 보내지 않는다
  assert.deepEqual(hudReducer(hud, init).keyLabels, []);
});

test("스크립트가 멈추면 질문을 닫고 계속 알리며, 다시 들어간 방이 멀쩡하면 사라진다", () => {
  const init = { t: "init", you: "1", title: "방", dimension: "3d" };
  const asked = hudReducer(initialHud, {
    t: "question",
    question: { id: 1, text: "?", choices: ["O"] },
  });

  const stopped = hudReducer(asked, { t: "scriptStopped" });
  assert.equal(stopped.isScriptStopped, true);
  assert.equal(stopped.isStoppedOnJoin, false);
  assert.equal(stopped.question, null);

  const late = hudReducer(initialHud, { ...init, scriptStopped: true });
  assert.equal(late.isScriptStopped, true);
  assert.equal(late.isStoppedOnJoin, true);
  // 옛 백엔드는 scriptStopped를 보내지 않는다
  assert.equal(hudReducer(late, init).isScriptStopped, false);
});

test("없는 게임이라 실패한 것은 다시 연결하면 지운다", () => {
  const gone = hudReducer(initialHud, { t: "fail", reason: "", isGone: true });
  assert.equal(gone.isGone, true);
  assert.equal(hudReducer(gone, { t: "start" }).isGone, false);
  // 다른 이유로 실패하면 다시 연결할 수 있다
  assert.equal(hudReducer(gone, { t: "fail", reason: "" }).isGone, false);
});
