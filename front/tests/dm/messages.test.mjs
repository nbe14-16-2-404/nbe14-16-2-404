// DM 대화 화면의 메시지 목록 처리. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  applyLatestPage,
  belongsTo,
  canSend,
  mergeMessages,
  parseMemberId,
} from "../../src/domain/dm/messages.ts";

const ME = 3;
const FRIEND = 4;

const msg = (id, senderId = FRIEND, receiverId = ME) => ({
  id,
  senderId,
  receiverId,
  content: `메시지 ${id}`,
  createdAt: "2027-01-20T03:00:00Z",
});

const ids = (messages) => messages.map((m) => m.id);

test("합치면 오래된 것부터 나오고 같은 메시지는 한 번만 들어간다", () => {
  const merged = mergeMessages([msg(1), msg(3)], [msg(3), msg(2), msg(4)]);

  assert.deepEqual(ids(merged), [1, 2, 3, 4]);
});

test("서버 응답은 최근 것부터 오지만 화면 목록은 오래된 것부터다", () => {
  assert.deepEqual(ids(mergeMessages([], [msg(3), msg(2), msg(1)])), [1, 2, 3]);
});

test("처음 받은 쪽은 그대로 쓰고 nextCursor도 받는다", () => {
  const result = applyLatestPage([], null, {
    messages: [msg(40), msg(39)],
    nextCursor: 39,
  });

  assert.deepEqual(ids(result.messages), [39, 40]);
  assert.equal(result.nextCursor, 39);
});

test("다시 받은 쪽이 화면 목록과 이어지면 합치고, 오래된 쪽 위치는 그대로 둔다", () => {
  // 화면에는 이전 메시지를 더 불러와 5~10이 있고, 더 오래된 쪽의 위치는 5다
  const existing = [5, 6, 7, 8, 9, 10].map((id) => msg(id));

  const result = applyLatestPage(existing, 5, {
    messages: [msg(12), msg(11), msg(10), msg(9)],
    nextCursor: 9,
  });

  assert.deepEqual(ids(result.messages), [5, 6, 7, 8, 9, 10, 11, 12]);
  assert.equal(result.nextCursor, 5);
});

test("다시 받은 쪽이 화면 목록과 이어지지 않으면 받은 쪽으로 바꾼다 (사이가 빠지지 않게)", () => {
  const existing = [1, 2, 3].map((id) => msg(id));

  // 끊긴 동안 4~50이 왔고, 최근 쪽은 21~50이다. 4~20이 빠진 채로 이어 붙이면 안 된다.
  const latest = [];
  for (let id = 50; id >= 21; id--) latest.push(msg(id));
  const result = applyLatestPage(existing, null, {
    messages: latest,
    nextCursor: 21,
  });

  assert.equal(result.messages.length, 30);
  assert.equal(result.messages[0].id, 21);
  assert.equal(result.nextCursor, 21);
});

test("받은 쪽이 대화 전체면(nextCursor가 null) 겹치지 않아도 합친다", () => {
  const result = applyLatestPage([msg(1)], null, {
    messages: [msg(3), msg(2)],
    nextCursor: null,
  });

  assert.deepEqual(ids(result.messages), [1, 2, 3]);
});

test("대화가 비어 있으면 빈 목록이 된다", () => {
  const result = applyLatestPage([], null, { messages: [], nextCursor: null });

  assert.deepEqual(result, { messages: [], nextCursor: null });
});

test("상대가 보낸 것과 내가 그 상대에게 보낸 것만 그 대화에 속한다", () => {
  assert.equal(belongsTo(msg(1, FRIEND, ME), ME, FRIEND), true);
  assert.equal(belongsTo(msg(1, ME, FRIEND), ME, FRIEND), true);
  // 다른 친구(5)가 보낸 메시지, 내가 다른 친구에게 보낸 메시지
  assert.equal(belongsTo(msg(1, 5, ME), ME, FRIEND), false);
  assert.equal(belongsTo(msg(1, ME, 5), ME, FRIEND), false);
});

test("비었거나 공백뿐이거나 500자를 넘으면 보낼 수 없다", () => {
  assert.equal(canSend(""), false);
  assert.equal(canSend("  \n "), false);
  assert.equal(canSend("가".repeat(501)), false);
  assert.equal(canSend("가".repeat(500)), true);
  assert.equal(canSend(" 안녕 "), true);
});

test("주소의 with 값은 양의 정수만 받는다", () => {
  assert.equal(parseMemberId("12"), 12);
  for (const bad of [null, "", "0", "-1", "1.5", "abc", "1e3", " 1", "01"])
    assert.equal(parseMemberId(bad), null);
});
