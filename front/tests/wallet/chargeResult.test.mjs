import assert from "node:assert/strict";
import test from "node:test";

import {
  canRetryConfirm,
  chargeFailNotice,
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

test("실패 이유는 토스 코드마다 다르게 보여 준다", () => {
  assert.equal(
    chargeFailNotice("PAY_PROCESS_CANCELED").title,
    "결제를 취소했어요",
  );
  assert.match(chargeFailNotice("REJECT_CARD_COMPANY").reason, /카드사/);
  assert.match(chargeFailNotice("PAY_PROCESS_ABORTED").reason, /중간에 멈췄/);
});

test("코드가 없거나 모르는 코드면 일반 안내를 보여 준다", () => {
  const unknown = chargeFailNotice(null);

  assert.equal(unknown.title, "결제하지 못했어요");
  assert.deepEqual(chargeFailNotice("NEW_CODE"), unknown);
  assert.deepEqual(chargeFailNotice("toString"), unknown);
});
