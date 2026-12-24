// 초안 저장과 발행의 순서와, 다른 곳에서 먼저 저장했을 때의 처리. 실행: pnpm test
import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";

import { DraftSaver } from "../../public/studio/draft-saver.js";

let server; // 서버의 초안 { savedAt, text }
let sent; // 서버가 받은 저장 요청
let published; // 발행한 초안
let asked; // 덮어쓸지 물은 말
let answer; // 물을 때마다 부르는 함수. 덮어쓸지 돌려준다
let failure; // 다음 저장을 처리한 뒤 이 오류로 답한다
let edits;
let saver;

const tick = () => new Promise((resolve) => setImmediate(resolve));
const store = (text) => (server = { savedAt: server.savedAt + 1, text });

beforeEach(() => {
  server = { savedAt: 1, text: "처음" };
  sent = [];
  published = [];
  asked = [];
  answer = () => true;
  failure = null;
  edits = 0;
  saver = new DraftSaver({
    savedAt: 1,
    api: {
      async saveDraft({ text, baseSavedAt }) {
        sent.push({ text, baseSavedAt });
        await tick();
        if (failure?.isLost === false) return takeFailure();
        if (baseSavedAt !== server.savedAt)
          return { error: { resultCode: "409-11" } };
        store(text);
        return failure ? takeFailure() : { data: server };
      },
      getDraft: async () => ({ data: server }),
      // 서버처럼 baseSavedAt 이 없으면 확인하지 않고 발행한다
      async publish(baseSavedAt) {
        if (baseSavedAt !== undefined && baseSavedAt !== server.savedAt)
          return { error: { resultCode: "409-11" } };
        published.push(server.text);
        return { data: { publishedVersion: published.length } };
      },
    },
    confirm: (message) => {
      asked.push(message);
      return answer();
    },
    getEdits: () => edits,
    saveNow: () => saver.send({ text: "편집" + edits }),
  });
});

function takeFailure() {
  const { resultCode } = failure;
  failure = null;
  return { error: { resultCode } };
}

test("저장하는 동안 고치고 다시 저장하면, 앞의 저장이 끝난 뒤 새 저장 시각으로 보낸다", async () => {
  const first = saver.save();
  assert.equal(saver.save(), first); // 고친 것이 없으면 함께 쓴다
  edits++;
  const second = saver.save();
  assert.equal(saver.save(), second);
  assert.equal(sent.length, 1);

  await second;

  assert.deepEqual(sent, [
    { text: "편집0", baseSavedAt: 1 },
    { text: "편집1", baseSavedAt: 2 },
  ]);
  assert.equal(asked.length, 0);
});

test("다른 곳에서 먼저 저장했을 때 취소하면 다시 보내지 않고, 다음에 저장하면 또 묻는다", async () => {
  store("다른 곳");
  answer = () => false;

  assert.deepEqual(await saver.save(), { cancelled: true });
  assert.equal(sent.length, 1);
  assert.equal(server.text, "다른 곳");

  await saver.save();
  assert.equal(asked.length, 2);
});

test("덮어쓸지 묻는 동안 또 저장됐으면 그 저장은 다시 묻고 덮어쓴다", async () => {
  store("다른 곳 1");
  answer = () => {
    if (asked.length === 1) store("다른 곳 2");
    return asked.length === 1;
  };

  assert.deepEqual(await saver.save(), { cancelled: true });

  assert.equal(asked.length, 2);
  assert.equal(server.text, "다른 곳 2");
});

test("응답을 못 받은 저장은 그 뒤에 다른 오류가 나도 다른 곳의 저장이라고 단정하지 않는다", async () => {
  failure = { resultCode: "503-0" }; // 저장은 됐지만 응답을 못 받았다
  await saver.save();
  failure = { resultCode: "400-1", isLost: false }; // 저장하지 않고 거절했다
  await saver.save();
  await saver.save();
  assert.match(asked[0], /결과를 받지 못했습니다/);

  // 저장에 성공했으면 그 뒤의 충돌은 다른 곳의 저장이다
  store("다른 곳");
  await saver.save();
  assert.match(asked[1], /다른 컴퓨터에서 먼저 저장됐습니다/);
});

/** 저장 결과에서 초안만 돌려준다. editor.js 의 saveNow 와 같다 */
const saveDraftOnly = async () =>
  (await saver.send({ text: "편집" + edits })).data ?? null;

test("방금 저장한 초안을 발행한다. 그사이 다른 곳에서 저장했으면 발행하지 않는다", async () => {
  saver.saveNow = saveDraftOnly;
  assert.deepEqual(await saver.saveAndPublish(), {
    data: { publishedVersion: 1 },
  });

  saver.saveNow = async () => {
    const draft = await saveDraftOnly();
    store("다른 곳");
    return draft;
  };
  const r = await saver.saveAndPublish();

  assert.equal(r.error.resultCode, "409-11");
  assert.deepEqual(published, ["편집0"]);
});

test("저장하지 못했거나 스크립트에 문법 오류가 있으면 발행하지 않는다", async () => {
  saver.saveNow = async () => null;
  assert.equal(await saver.saveAndPublish(), null);

  saver.saveNow = async () => ({ savedAt: 1, scriptError: "1번째 줄" });
  assert.deepEqual(await saver.saveAndPublish(), { scriptError: "1번째 줄" });

  assert.deepEqual(published, []);
});
