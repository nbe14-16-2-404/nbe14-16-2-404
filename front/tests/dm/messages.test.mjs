// DM 대화 화면의 메시지 목록 처리. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  EMPTY_CONVERSATION,
  applyLatestPage,
  applyLiveMessage,
  belongsTo,
  canSend,
  draftAfterSent,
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

const state = (messageIds, nextCursor, syncedId) => ({
  messages: messageIds.map((id) => msg(id)),
  nextCursor,
  syncedId,
});

// id가 from부터 to까지인 최근 쪽 (서버처럼 최근 것부터)
const page = (from, to, nextCursor) => {
  const messages = [];
  for (let id = to; id >= from; id--) messages.push(msg(id));

  return { messages, nextCursor };
};

test("처음 받은 쪽은 그대로 쓰고 nextCursor와 받은 곳을 기억한다", () => {
  const result = applyLatestPage(EMPTY_CONVERSATION, page(39, 40, 39));

  assert.deepEqual(ids(result.messages), [39, 40]);
  assert.equal(result.nextCursor, 39);
  assert.equal(result.syncedId, 40);
});

test("첫 쪽을 받기 전에 메시지가 먼저 들어와 있어도 더 오래된 쪽의 위치를 받는다", () => {
  // 첫 조회가 끝나기 전에 실시간으로 60이 왔다. 커서는 '더 없음'이 아니라 '아직 모름'이다.
  const result = applyLatestPage(state([60], null, null), page(31, 60, 31));

  assert.equal(result.messages.length, 30);
  assert.equal(result.nextCursor, 31);
  assert.equal(result.syncedId, 60);
});

test("첫 쪽보다 새 메시지가 먼저 들어와 있으면 합친다", () => {
  // 조회를 보낸 뒤 61을 내가 보냈고, 조회 결과에는 60까지만 있다
  const result = applyLatestPage(state([61], null, null), page(31, 60, 31));

  assert.equal(result.messages.length, 31);
  assert.equal(result.messages.at(-1).id, 61);
  assert.equal(result.nextCursor, 31);
});

test("다시 받은 쪽이 지난번에 받은 곳과 이어지면 합치고, 더 불러온 옛 메시지와 그 위치는 그대로 둔다", () => {
  // 화면에는 이전 메시지를 더 불러와 5~10이 있고, 더 오래된 쪽의 위치는 5다
  const result = applyLatestPage(
    state([5, 6, 7, 8, 9, 10], 5, 10),
    page(9, 12, 9),
  );

  assert.deepEqual(ids(result.messages), [5, 6, 7, 8, 9, 10, 11, 12]);
  assert.equal(result.nextCursor, 5);
  assert.equal(result.syncedId, 12);
});

test("다시 받은 쪽이 이어지지 않으면 받은 쪽부터 다시 시작한다 (사이가 빠지지 않게)", () => {
  // 끊긴 동안 4~50이 왔고, 최근 쪽은 21~50이다. 4~20이 빠진 채로 이어 붙이면 안 된다.
  const result = applyLatestPage(state([1, 2, 3], null, 3), page(21, 50, 21));

  assert.equal(result.messages.length, 30);
  assert.equal(result.messages[0].id, 21);
  assert.equal(result.nextCursor, 21);
  assert.equal(result.syncedId, 50);
});

test("끊긴 동안 내가 보낸 메시지가 목록 끝에 있어도 빠진 구간을 알아챈다", () => {
  // 1~3까지 받은 뒤 끊겼고, 끊긴 동안 내가 60을 보냈다(REST라 붙는다). 그사이 상대가 4~59를 보냈다.
  // 목록의 가장 새 id(60)로 비교하면 이어진 것처럼 보이지만, 빠짐없이 받은 곳은 3이다.
  const result = applyLatestPage(
    state([1, 2, 3, 60], null, 3),
    page(31, 60, 31),
  );

  assert.equal(result.messages[0].id, 31);
  assert.equal(result.messages.length, 30);
  // 4~30을 다시 받을 수 있어야 한다
  assert.equal(result.nextCursor, 31);
});

test("받은 쪽부터 다시 시작할 때, 조회하는 사이 온 더 새 메시지는 남긴다", () => {
  // 재연결 직후 구독으로 61이 먼저 붙었고, 조회 결과는 31~60이다
  const result = applyLatestPage(
    state([1, 2, 3, 61], null, 3),
    page(31, 60, 31),
  );

  assert.deepEqual(
    [result.messages[0].id, result.messages.at(-1).id],
    [31, 61],
  );
  // 조회하는 사이 온 61도 받은 쪽에 이어지므로, 빠짐없이 받은 곳은 61이다 (거기까지 읽음으로 표시할 수 있다)
  assert.equal(result.syncedId, 61);
});

test("첫 쪽을 받는 사이 온 메시지까지 빠짐없이 받은 것으로 본다", () => {
  // 조회를 보낸 뒤 상대의 61이 실시간으로 왔고, 조회 결과에는 60까지만 있다
  const result = applyLatestPage(state([61], null, null), page(31, 60, 31));

  assert.equal(result.syncedId, 61);
});

test("받은 쪽이 대화 전체면(nextCursor가 null) 겹치지 않아도 합치고, 더 오래된 쪽은 없다", () => {
  const result = applyLatestPage(state([1], null, 1), page(2, 3, null));

  assert.deepEqual(ids(result.messages), [1, 2, 3]);
  assert.equal(result.nextCursor, null);
});

test("대화가 비어 있으면 빈 목록이 되고, 한 쪽을 받은 것으로 기억한다", () => {
  const result = applyLatestPage(EMPTY_CONVERSATION, {
    messages: [],
    nextCursor: null,
  });

  assert.deepEqual(result, { messages: [], nextCursor: null, syncedId: 0 });
});

test("빈 대화에서 시작해 실시간으로만 쌓인 뒤 다시 받아도 빠진 것으로 보지 않는다", () => {
  // 빈 대화를 받은 뒤(syncedId 0) 실시간으로 1, 2가 왔고, 다시 연결해 1~2를 받았다
  const result = applyLatestPage(state([1, 2], null, 0), page(1, 2, null));

  assert.deepEqual(ids(result.messages), [1, 2]);
});

test("다시 받았는데 비어 있으면 그대로 둔다", () => {
  const before = state([1, 2], null, 2);

  assert.equal(
    applyLatestPage(before, { messages: [], nextCursor: null }),
    before,
  );
});

const live = { caughtUp: true, fromMe: false };

test("실시간으로 한 쪽보다 많이 받은 뒤 다시 연결돼도 목록을 새로 시작하지 않는다", () => {
  // 1~60을 갖고 있고(더 불러온 옛 메시지 포함) 60까지 받은 것이 확인돼 있다
  let current = state(
    Array.from({ length: 60 }, (_, i) => i + 1),
    null,
    60,
  );
  // 연결된 채로 61~100을 실시간으로 모두 받았다
  for (let id = 61; id <= 100; id++)
    current = applyLiveMessage(current, msg(id), live);

  const result = applyLatestPage(current, page(71, 100, 71));

  assert.equal(result.messages.length, 100);
  assert.equal(result.messages[0].id, 1);
  assert.equal(result.nextCursor, null);
});

test("다시 연결된 뒤 최근 쪽을 반영하기 전에 온 메시지는 받은 곳을 올리지 않는다", () => {
  // 3까지 받고 끊겼다. 다시 연결되자마자 61이 먼저 왔다(4~60은 놓쳤다).
  const current = applyLiveMessage(state([1, 2, 3], null, 3), msg(61), {
    caughtUp: false,
    fromMe: false,
  });

  assert.equal(current.syncedId, 3);
  assert.deepEqual(ids(current.messages), [1, 2, 3, 61]);
  // 그래서 빠진 구간을 알아챈다
  assert.equal(applyLatestPage(current, page(32, 61, 32)).messages[0].id, 32);
});

test("내가 보낸 메시지는 받은 곳을 올리지 않는다", () => {
  const current = applyLiveMessage(
    state([1, 2, 3], null, 3),
    msg(60, ME, FRIEND),
    {
      caughtUp: true,
      fromMe: true,
    },
  );

  assert.equal(current.syncedId, 3);
});

test("첫 쪽을 받기 전에 온 메시지는 붙이기만 한다", () => {
  const current = applyLiveMessage(EMPTY_CONVERSATION, msg(60), live);

  assert.equal(current.syncedId, null);
  assert.deepEqual(ids(current.messages), [60]);
});

test("같은 메시지가 실시간으로 두 번 와도 한 번만 들어가고, 받은 곳은 뒤로 가지 않는다", () => {
  let current = applyLiveMessage(state([1, 2], null, 2), msg(5), live);
  current = applyLiveMessage(current, msg(5), live);
  current = applyLiveMessage(current, msg(4), live);

  assert.deepEqual(ids(current.messages), [1, 2, 4, 5]);
  assert.equal(current.syncedId, 5);
});

test("보낸 뒤 입력창: 그대로면 비우고, 이어 쓴 글은 남기고, 고친 글은 건드리지 않는다", () => {
  assert.equal(draftAfterSent("안녕", "안녕"), "");
  assert.equal(draftAfterSent("안녕\n잘 지내?", "안녕"), "잘 지내?");
  assert.equal(draftAfterSent("안녕하세요", "안녕"), "하세요");
  assert.equal(draftAfterSent("반가워", "안녕"), "반가워");
  assert.equal(draftAfterSent("", "안녕"), "");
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
