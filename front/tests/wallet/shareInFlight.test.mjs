import assert from "node:assert/strict";
import test from "node:test";

import { shareInFlight } from "../../src/domain/wallet/shareInFlight.ts";

test("같은 주문의 요청이 진행 중이면 한 번만 보내고 결과를 함께 받는다", async () => {
  const share = shareInFlight();
  const { promise, resolve } = Promise.withResolvers();
  let sent = 0;
  const send = () => {
    sent += 1;
    return promise;
  };

  const first = share("o1", send);
  const second = share("o1", send);
  resolve("done");

  assert.deepEqual(await Promise.all([first, second]), ["done", "done"]);
  assert.equal(sent, 1);
});

test("끝난 뒤에는 새로 보낸다 (다시 확인)", async () => {
  const share = shareInFlight();

  assert.equal(await share("o1", async () => "실패"), "실패");
  assert.equal(await share("o1", async () => "성공"), "성공");
});

test("요청이 오류로 끝나도 다음에는 새로 보낸다", async () => {
  const share = shareInFlight();

  await assert.rejects(
    share("o1", async () => {
      throw new Error("끊김");
    }),
  );
  assert.equal(await share("o1", async () => "성공"), "성공");
});

test("다른 주문은 따로 보낸다", async () => {
  const share = shareInFlight();

  const results = await Promise.all([
    share("o1", async () => "첫째"),
    share("o2", async () => "둘째"),
  ]);
  assert.deepEqual(results, ["첫째", "둘째"]);
});
