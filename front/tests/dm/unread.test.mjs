import assert from "node:assert/strict";
import { test } from "node:test";

import {
  NO_UNREAD,
  addUnread,
  badgeText,
  countsFromServer,
  setUnread,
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
