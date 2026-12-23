// 게임 방 연결이 끊겼을 때 다시 연결할지 정하는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { hudReducer, initialHud } from "../../src/domain/play/hudState.ts";
import {
  RETRY_DELAYS,
  Reconnector,
  isRejected,
  isTemporary,
  withTimeout,
} from "../../src/domain/play/reconnect.ts";

/** 그만둘 때까지 계속 실패시키며 받은 시간들(초) */
function failAll(reconnector, now) {
  const delays = [];
  for (let d; (d = reconnector.nextDelay(now)) !== null;) delays.push(d / 1000);
  return delays;
}

test("한 번도 들어가지 못했으면 다시 시도하지 않는다", () => {
  assert.equal(new Reconnector().nextDelay(0), null);
});

test("플레이하다가 끊기면 간격을 늘려 가며 정해진 횟수만 다시 연결한다", () => {
  const reconnector = new Reconnector();
  reconnector.joined(0);

  assert.deepEqual(failAll(reconnector, 60_000), RETRY_DELAYS);
});

test("들어가자마자 끊기기를 반복하면 횟수를 되돌리지 않아 결국 멈춘다", () => {
  const reconnector = new Reconnector();
  const delays = [];
  for (let now = 0; delays.length < 20; now += 1000) {
    reconnector.joined(now);
    const delay = reconnector.nextDelay(now + 500);
    if (delay === null) break;
    delays.push(delay / 1000);
  }

  assert.deepEqual(delays, RETRY_DELAYS);
});

test("시도가 오래 걸리면 횟수가 남았어도 끊긴 지 90초가 지나면 그만둔다", () => {
  const reconnector = new Reconnector();
  reconnector.joined(0);

  assert.equal(reconnector.nextDelay(60_000), 1000);
  // 마지막 시도는 90초가 되는 때에 맞춘다
  assert.equal(reconnector.nextDelay(149_500), 500);
  assert.equal(reconnector.nextDelay(150_000), null);
});

test("요청이 제때 끝나지 않으면 다시 시도할 수 있는 실패로 본다", async () => {
  const done = { ok: true, data: 1 };
  assert.equal(await withTimeout(Promise.resolve(done), 1000), done);

  const late = await withTimeout(new Promise(() => {}), 5);
  assert.equal(late.ok, false);
  assert.equal(isTemporary(late.resultCode), true);
});

test("다시 들어가 오래 플레이했으면 횟수를 처음부터 센다", () => {
  const reconnector = new Reconnector();
  reconnector.joined(0);
  reconnector.nextDelay(1000);
  reconnector.nextDelay(2000);
  reconnector.joined(5000);

  assert.deepEqual(failAll(reconnector, 65_000), RETRY_DELAYS);
});

test("서버가 거절한 것만 다시 연결하지 않는다", () => {
  // 1001: 서버 종료, 1006: 네트워크 끊김, 1011: 서버 오류
  assert.deepEqual([1001, 1006, 1011].map(isRejected), [false, false, false]);
  assert.deepEqual([1007, 1008].map(isRejected), [true, true]);

  assert.deepEqual([undefined, "500-1", "503-1"].map(isTemporary), [
    true,
    true,
    true,
  ]);
  assert.deepEqual(["401-1", "404-1", "409-7"].map(isTemporary), [
    false,
    false,
    false,
  ]);
});

test("다시 연결하는 동안 제목과 채팅은 남기고 순위표와 알림은 비운다", () => {
  const playing = [
    { t: "game", title: "점프맵", official: true },
    { t: "chat", name: "가", text: "안녕" },
    { t: "msg", text: "알림" },
    { t: "stats", rows: [{ id: "1", name: "가", stats: {} }] },
  ].reduce(hudReducer, initialHud);

  const hud = hudReducer(playing, { t: "reconnect" });

  assert.equal(hud.phase, "reconnecting");
  assert.equal(hud.title, "점프맵");
  assert.equal(hud.chat.length, 1);
  assert.deepEqual([hud.rows, hud.toasts], [[], []]);
  // 남은 채팅과 key가 겹치지 않아야 한다
  assert.equal(hud.nextKey, playing.nextKey);
});
