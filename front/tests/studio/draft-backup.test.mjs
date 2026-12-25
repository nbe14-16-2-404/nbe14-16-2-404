// 저장하지 못한 편집을 보관하고 찾는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";

import { DraftBackup } from "../../public/studio/draft-backup.js";
import { DraftSaver } from "../../public/studio/draft-saver.js";

const DAY = 24 * 60 * 60 * 1000;
let storage;
let locks;
let time;

/** 탭 하나를 연다. close() 하면 브라우저처럼 잠금이 풀린다 */
function openTab(gameId) {
  const tab = new DraftBackup(gameId, { storage, locks, now: () => time });
  return Object.assign(tab, { close: () => locks.names.delete(tab.key) });
}

function fillStorage() {
  Object.getPrototypeOf(storage).setItem = () => {
    throw new Error("QuotaExceededError");
  };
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
    request(name, ...rest) {
      const run = rest.at(-1);
      if (locks.names.has(name)) return run(null); // ifAvailable
      locks.names.add(name);
      return run({ name }).then(() => locks.names.delete(name));
    },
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
    olderCount: 0,
  });
});

test("브라우저가 잠금을 늦게 풀어도, 떠난 탭의 편집을 찾는다", async () => {
  const left = openTab(1);
  left.write({ title: "처음" }, "t1");
  left.release();
  await Promise.resolve();

  // 되살려서 넘겨받은 편집도 떠날 때 놓는다
  const second = openTab(1);
  await second.restore(await second.findLost(), {}, () => {});
  assert.equal(await openTab(1).findLost(), null);
  second.release();
  await Promise.resolve();

  assert.equal((await openTab(1).findLost()).content.title, "처음");
});

test("떠났던 화면이 뒤로 가기로 살아나면 이어서 보관하고, 그사이 넘어간 편집은 건드리지 않는다", async () => {
  const page = openTab(1);
  const { key } = page;
  page.write({ title: "처음" }, "t1");
  page.release();
  await Promise.resolve();
  await page.resume();
  assert.equal(page.key, key);
  assert.equal(await openTab(1).findLost(), null); // 다시 고치는 중이다

  page.release();
  await Promise.resolve();
  const other = openTab(1);
  await other.restore(await other.findLost(), {}, () => {});
  await page.resume();
  page.write({ title: "살아난 화면" }, "t1");

  assert.notEqual(page.key, key);
  assert.equal(other.read(key).content.title, "처음");
  assert.equal(await openTab(1).findLost(), null);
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

  const lost = await openTab(1).findLost();
  assert.equal(lost.key, recent.key);
  assert.equal(lost.olderCount, 1);
  assert.deepEqual(
    [broken, expired, older].map((tab) => storage.getItem(tab.key) !== null),
    [false, false, true],
  );
});

test("되살린 편집은 저장 공간이 가득 차도 남아 있고, 고치기 시작한 초안의 시각으로 저장한다", async () => {
  const closed = openTab(1);
  closed.write({ title: "되살릴 것" }, "t1");
  closed.close();
  const [tab, other] = [openTab(1), openTab(1)];
  const lost = await tab.findLost();
  const requests = [];
  const saver = new DraftSaver({
    savedAt: "t2", // 그 뒤에 다른 곳에서 저장했다
    api: {
      saveDraft: async (body) => {
        requests.push(body);
        return { data: { savedAt: "t3" } };
      },
    },
  });
  fillStorage();

  let shown;
  await tab.restore(lost, saver, (content) => (shown = content));
  await other.discard(lost); // 두 탭이 함께 물었을 때 늦게 고른 쪽

  assert.deepEqual(shown, { title: "되살릴 것" });
  assert.deepEqual(tab.read(tab.key).content, { title: "되살릴 것" });
  assert.equal(await openTab(1).findLost(), null);

  await saver.send(shown);
  assert.equal(requests[0].baseSavedAt, "t1");
  tab.clear();
  assert.deepEqual(Object.keys(storage), []);
});

test("버리면 다시 묻지 않는다", async () => {
  const closed = openTab(1);
  closed.write({}, "t1");
  closed.close();
  const tab = openTab(1);

  await tab.discard(await tab.findLost());

  assert.deepEqual(Object.keys(storage), []);
});

test("저장 공간이 가득 차면 앞서 보관한 것을 남기고 알린다", () => {
  const tab = openTab(1);
  assert.equal(tab.write({ title: "앞" }, "t1"), true);
  const saved = storage.getItem(tab.key);
  fillStorage();

  assert.equal(tab.write({ title: "뒤" }, "t1"), false);

  assert.equal(storage.getItem(tab.key), saved);
});
