// 저장하지 못한 편집을 보관하고 찾는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";

import { DraftBackup } from "../../public/studio/draft-backup.js";

const DAY = 24 * 60 * 60 * 1000;
let storage;
let locks;
let time;

/** 탭 하나를 연다. close() 하면 브라우저처럼 잠금이 풀린다 */
function openTab(gameId) {
  const tab = new DraftBackup(gameId, { storage, locks, now: () => time });
  return Object.assign(tab, { close: () => locks.names.delete(tab.key) });
}

beforeEach(() => {
  time = 100 * DAY;
  // localStorage 처럼 키는 Object.keys 로 보이고 메서드는 보이지 않는다
  storage = Object.create({
    getItem(key) {
      return this[key] ?? null;
    },
    setItem(key, value) {
      this[key] = value;
    },
    removeItem(key) {
      delete this[key];
    },
  });
  locks = {
    names: new Set(),
    request: (name) => locks.names.add(name),
    query: async () => ({ held: [...locks.names].map((name) => ({ name })) }),
  };
});

test("닫힌 탭이 저장하지 못한 편집을 고치던 초안의 시각과 함께 찾는다", async () => {
  const tab = openTab(1);
  tab.write({ title: "점프맵" }, "t1");
  tab.close();

  const lost = await openTab(1).findLost();

  assert.deepEqual(lost, {
    key: tab.key,
    at: time,
    baseSavedAt: "t1",
    content: { title: "점프맵" },
  });
});

test("다른 탭에서 지금 고치고 있는 편집과 다른 게임의 편집은 찾지 않는다", async () => {
  openTab(1).write({}, "t1");
  const other = openTab(11);
  other.write({}, "t1");
  other.close();

  assert.equal(await openTab(1).findLost(), null);
  assert.ok(storage.getItem(other.key));
});

test("저장했으면 남지 않는다", async () => {
  const tab = openTab(1);
  tab.write({}, "t1");
  tab.clear();
  tab.close();

  assert.equal(await openTab(1).findLost(), null);
});

test("여러 개면 가장 최근 것을 준다. 읽을 수 없거나 30일이 지난 것은 지운다", async () => {
  const tabs = [1, 1, 1, 2].map(openTab);
  const [recent, older, broken, expired] = tabs;
  expired.write({}, "t1");
  time += 31 * DAY;
  older.write({}, "t1");
  time += 1;
  recent.write({}, "t1");
  storage.setItem(broken.key, "{");
  tabs.forEach((tab) => tab.close());

  assert.equal((await openTab(1).findLost()).key, recent.key);
  assert.deepEqual(
    [broken, expired, older].map((tab) => storage.getItem(tab.key) !== null),
    [false, false, true],
  );
});

test("저장 공간이 가득 차면 앞서 보관한 것을 남긴다", () => {
  const tab = openTab(1);
  tab.write({ title: "앞" }, "t1");
  const saved = storage.getItem(tab.key);
  Object.getPrototypeOf(storage).setItem = () => {
    throw new Error("QuotaExceededError");
  };

  tab.write({ title: "뒤" }, "t1");

  assert.equal(storage.getItem(tab.key), saved);
});
