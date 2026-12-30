import assert from "node:assert/strict";
import test from "node:test";

import {
  canRetryConfirm,
  readChargeParams,
} from "../../src/domain/wallet/chargeResult.ts";

const read = (query) => readChargeParams(new URLSearchParams(query));

test("토스가 붙여 준 값을 읽고 금액은 숫자로 바꾼다", () => {
  assert.deepEqual(read("paymentKey=pk&orderId=o1&amount=1000"), {
    paymentKey: "pk",
    orderId: "o1",
    amount: 1000,
  });
});

test("값이 빠졌거나 금액이 숫자가 아니면 null", () => {
  assert.equal(read("orderId=o1&amount=1000"), null);
  assert.equal(read("paymentKey=pk&amount=1000"), null);
  assert.equal(read("paymentKey=pk&orderId=o1"), null);
  assert.equal(read("paymentKey=pk&orderId=o1&amount="), null);
  assert.equal(read("paymentKey=pk&orderId=o1&amount=abc"), null);
});

test("결과를 모르는 실패만 다시 확인할 수 있다", () => {
  assert.equal(canRetryConfirm(undefined), true);
  assert.equal(canRetryConfirm("503-4"), true);
  assert.equal(canRetryConfirm("400-11"), false);
  assert.equal(canRetryConfirm("409-12"), false);
});
