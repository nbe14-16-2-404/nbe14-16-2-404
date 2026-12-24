import assert from "node:assert/strict";
import { test } from "node:test";

import {
  NO_UNREAD,
  addUnread,
  badgeText,
  countsFromServer,
  fetchDecision,
  isLatestReadRequest,
  markReadRetryDelay,
  readTarget,
  setUnread,
  shouldCountLive,
  totalUnread,
} from "../../src/domain/dm/unread.ts";

const entries = (counts) => [...counts.entries()].sort((a, b) => a[0] - b[0]);

test("서버가 준 개수로 만든다. 0인 상대는 넣지 않는다", () => {
  const counts = countsFromServer([
    { memberId: 4, count: 2 },
    { memberId: 5, count: 0 },
    { memberId: 6, count: 1 },
  ]);

  assert.deepEqual(entries(counts), [
    [4, 2],
    [6, 1],
  ]);
});

test("메시지를 받으면 그 상대의 개수가 하나 는다. 처음이면 1이 된다", () => {
  let counts = addUnread(NO_UNREAD, 4);
  counts = addUnread(counts, 4);
  counts = addUnread(counts, 5);

  assert.deepEqual(entries(counts), [
    [4, 2],
    [5, 1],
  ]);
});

test("원래 값은 바꾸지 않는다", () => {
  const before = countsFromServer([{ memberId: 4, count: 2 }]);

  addUnread(before, 4);
  setUnread(before, 4, 0);

  assert.deepEqual(entries(before), [[4, 2]]);
  assert.equal(NO_UNREAD.size, 0);
});

test("개수를 0으로 정하면 그 상대가 빠지고, 다른 상대는 그대로다", () => {
  const counts = setUnread(
    countsFromServer([
      { memberId: 4, count: 2 },
      { memberId: 5, count: 3 },
    ]),
    4,
    0,
  );

  assert.deepEqual(entries(counts), [[5, 3]]);
});

test("개수를 정할 때 남은 것이 있으면 그 값이 된다 (읽는 사이 새 메시지가 온 경우)", () => {
  const counts = setUnread(countsFromServer([{ memberId: 4, count: 5 }]), 4, 1);

  assert.deepEqual(entries(counts), [[4, 1]]);
});

test("합계를 구한다. 열어 둔 대화의 상대는 뺄 수 있다", () => {
  const counts = countsFromServer([
    { memberId: 4, count: 2 },
    { memberId: 5, count: 3 },
  ]);

  assert.equal(totalUnread(counts), 5);
  assert.equal(totalUnread(counts, 4), 3);
  assert.equal(totalUnread(counts, 999), 5);
  assert.equal(totalUnread(NO_UNREAD), 0);
});

test("배지 글자는 99를 넘으면 99+로 줄인다", () => {
  assert.equal(badgeText(1), "1");
  assert.equal(badgeText(99), "99");
  assert.equal(badgeText(100), "99+");
});

test("실시간으로 받은 메시지는 개수에 더한다. 보이는 탭에서 읽고 있는 대화의 것만 더하지 않는다", () => {
  const reading = { readingMemberId: 4, pageVisible: true };

  assert.equal(shouldCountLive({ senderId: 4, ...reading }), false);
  // 다른 친구가 보낸 것
  assert.equal(shouldCountLive({ senderId: 5, ...reading }), true);
});

test("탭이 보이지 않으면 읽고 있는 대화의 메시지도 개수에 더한다", () => {
  assert.equal(
    shouldCountLive({ senderId: 4, readingMemberId: 4, pageVisible: false }),
    true,
  );
});

test("읽고 있는 대화가 없으면(기록을 받는 중이거나 대화를 열지 않음) 개수에 더한다", () => {
  assert.equal(
    shouldCountLive({ senderId: 4, readingMemberId: null, pageVisible: true }),
    true,
  );
});

test("빠짐없이 받은 곳이 이미 표시한 곳보다 뒤면 거기까지 읽음으로 표시한다", () => {
  assert.equal(
    readTarget({ pageVisible: true, syncedId: 12, markedReadId: 10 }),
    12,
  );
  // 대화를 처음 열었을 때
  assert.equal(
    readTarget({ pageVisible: true, syncedId: 12, markedReadId: 0 }),
    12,
  );
});

test("읽음 표시를 보내지 않는 경우: 탭이 가려짐, 기록을 못 받음, 이미 표시함, 메시지가 없음", () => {
  assert.equal(
    readTarget({ pageVisible: false, syncedId: 12, markedReadId: 10 }),
    null,
  );
  assert.equal(
    readTarget({ pageVisible: true, syncedId: null, markedReadId: 0 }),
    null,
  );
  assert.equal(
    readTarget({ pageVisible: true, syncedId: 12, markedReadId: 12 }),
    null,
  );
  // 빈 대화는 받은 곳이 0이다
  assert.equal(
    readTarget({ pageVisible: true, syncedId: 0, markedReadId: 0 }),
    null,
  );
});

test("개수를 받는 사이 바뀐 것이 없으면 받은 값을 쓴다", () => {
  assert.equal(
    fetchDecision({ versionAtStart: 3, versionNow: 3, tries: 1, maxTries: 3 }),
    "apply",
  );
});

test("개수를 받는 사이 바뀌었으면 다시 받고, 마지막 시도에서는 그대로 쓴다", () => {
  const changed = { versionAtStart: 3, versionNow: 4, maxTries: 3 };

  assert.equal(fetchDecision({ ...changed, tries: 1 }), "retry");
  assert.equal(fetchDecision({ ...changed, tries: 2 }), "retry");
  assert.equal(fetchDecision({ ...changed, tries: 3 }), "apply");
});

test("더 뒤까지 읽음 표시를 요청한 뒤에 온 옛 응답의 개수는 쓰지 않는다", () => {
  // M1(10), M2(11)까지 차례로 요청했는데 M1의 응답이 늦게 왔다
  assert.equal(isLatestReadRequest(10, 11), false);
  assert.equal(isLatestReadRequest(11, 11), true);
  // 요청 기록이 없으면(계정을 바꾼 직후 등) 쓴다
  assert.equal(isLatestReadRequest(10, undefined), true);
});

test("읽음 표시가 실패하면 간격을 늘려 가며 세 번까지 다시 보내고, 그 뒤에는 그만둔다", () => {
  assert.equal(markReadRetryDelay(1), 2000);
  assert.equal(markReadRetryDelay(2), 5000);
  assert.equal(markReadRetryDelay(3), 15000);
  assert.equal(markReadRetryDelay(4), null);
});
