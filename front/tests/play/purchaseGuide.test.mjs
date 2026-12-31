// 구매 창의 안내. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { purchaseGuide } from "../../src/domain/play/purchaseGuide.ts";

const notEnough = { msg: "코인 잔액이 부족합니다.", resultCode: "400-8" };
const disconnected = { msg: "서버에 연결할 수 없어요." };

for (const [name, balance, failure, expected] of [
  ["잔액이 가격과 같으면 살 수 있다", 50, null, { shortage: 0, error: "" }],
  ["잔액이 모자라면 충전을 안내한다", 20, null, { shortage: 30, error: "" }],
  ["잔액을 모르면 막지 않는다", null, null, { shortage: 0, error: "" }],
  [
    "서버가 잔액 부족이라고 하면 오류 대신 모자란 코인을 보여 준다",
    0,
    notEnough,
    { shortage: 50, error: "" },
  ],
  [
    "잔액 부족 뒤에 잔액을 다시 불러오지 못하면 서버의 오류를 보여 준다",
    null,
    notEnough,
    { shortage: 0, error: notEnough.msg },
  ],
  [
    "잔액 부족 뒤에 충전하면 옛 오류를 남기지 않는다",
    80,
    notEnough,
    { shortage: 0, error: "" },
  ],
  [
    "응답을 못 받았으면 이미 사졌을 수 있으므로, 잔액이 줄었어도 다시 누를 수 있다",
    0,
    disconnected,
    { shortage: 0, error: disconnected.msg },
  ],
])
  test(name, () => {
    assert.deepEqual(purchaseGuide(balance, 50, failure), expected);
  });
