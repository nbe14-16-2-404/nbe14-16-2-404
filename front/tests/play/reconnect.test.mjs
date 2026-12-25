// 게임 방 연결이 끊겼을 때 다시 연결할지 정하는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { hudReducer, initialHud } from "../../src/domain/play/hudState.ts";
import {
  RETRY_DELAYS,
  Reconnector,
  isRejected,
  isTemporary,
  watchSilence,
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
  // 4001: 입장권 만료(배포 중 서버가 바뀜), 4002: 방이 꽉 참(내 옛 연결이 아직 자리를 차지함)
  for (const code of [1001, 1006, 1011, 4001, 4002])
    assert.equal(isRejected(code), false, code);
  assert.deepEqual([1007, 1008].map(isRejected), [true, true]);

  for (const code of [undefined, "500-1", "503-1", "409-7"])
    assert.equal(isTemporary(code), true, code);
  for (const code of ["401-1", "403-5", "404-1"])
    assert.equal(isTemporary(code), false, code);
});

test("맵을 받기 전에는 30초, 받은 뒤에는 10초 동안 조용하면 끊긴 것으로 보고 한 번만 알린다", (t) => {
  t.mock.timers.enable({ apis: ["setInterval"] });
  for (const [hasInit, seconds] of [
    [false, 30],
    [true, 10],
  ]) {
    let count = 0;
    watchSilence(
      () => hasInit,
      () => count++,
    );

    t.mock.timers.tick((seconds - 1) * 1000);
    assert.equal(count, 0);
    t.mock.timers.tick(1000);
    assert.equal(count, 1);
    t.mock.timers.tick(100_000);
    assert.equal(count, 1);
  }
});

test("메시지를 받으면 처음부터 다시 세고, 멈춘 뒤에는 알리지 않는다", (t) => {
  t.mock.timers.enable({ apis: ["setInterval"] });
  let count = 0;
  const watch = watchSilence(
    () => true,
    () => count++,
  );

  t.mock.timers.tick(9000);
  watch.heard();
  t.mock.timers.tick(9000);
  assert.equal(count, 0);

  watch.stop();
  t.mock.timers.tick(100_000);
  assert.equal(count, 0);
});

test("다시 연결하는 동안 제목과 채팅은 남기고 순위표와 알림, 화면 글자는 비운다", () => {
  const playing = [
    { t: "game", title: "점프맵", official: true },
    { t: "chat", name: "가", text: "안녕" },
    { t: "msg", text: "알림" },
    { t: "screenText", text: "1라운드" },
    { t: "stats", rows: [{ id: "1", name: "가", stats: {} }] },
  ].reduce(hudReducer, initialHud);

  assert.equal(playing.screenText, "1라운드");

  const hud = hudReducer(playing, { t: "reconnect" });

  assert.equal(hud.phase, "reconnecting");
  assert.equal(hud.title, "점프맵");
  assert.equal(hud.chat.length, 1);
  assert.deepEqual([hud.rows, hud.toasts, hud.screenText], [[], [], ""]);
  // 남은 채팅과 key가 겹치지 않아야 한다
  assert.equal(hud.nextKey, playing.nextKey);
});
