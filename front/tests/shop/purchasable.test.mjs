import assert from "node:assert/strict";
import test from "node:test";

import {
  pageToMoveTo,
  purchaseStateOf,
  shouldKeepKey,
} from "../../src/domain/shop/purchasable.ts";

const product = (over = {}) => ({
  price: 30,
  owned: false,
  mine: false,
  ...over,
});

test("잔액이 가격 이상이면 살 수 있다 (딱 맞아도 된다)", () => {
  assert.equal(purchaseStateOf(product(), 30), "BUYABLE");
  assert.equal(purchaseStateOf(product(), 31), "BUYABLE");
});

test("잔액이 1코인이라도 모자라면 살 수 없다", () => {
  assert.equal(purchaseStateOf(product(), 29), "NOT_ENOUGH");
  assert.equal(purchaseStateOf(product(), 0), "NOT_ENOUGH");
});

test("잔액을 아직 모르면 살 수 없다", () => {
  assert.equal(purchaseStateOf(product(), null), "UNKNOWN_BALANCE");
});

test("이미 가진 상품과 내 상품은 잔액과 상관없이 그 상태로 나온다", () => {
  for (const balance of [null, 0, 1000]) {
    assert.equal(purchaseStateOf(product({ owned: true }), balance), "OWNED");
    assert.equal(purchaseStateOf(product({ mine: true }), balance), "MINE");
  }
});

test("서버가 답한 실패는 새 키로, 답을 못 받은 실패는 같은 키로 다시 보낸다", () => {
  assert.equal(shouldKeepKey(undefined), true);
  assert.equal(shouldKeepKey("400-8"), false);
  assert.equal(shouldKeepKey("500-1"), false);
});

test("보던 쪽이 사라졌으면 마지막 쪽으로 옮기고, 남아 있으면 옮기지 않는다", () => {
  assert.equal(pageToMoveTo(2, 1), 1);
  assert.equal(pageToMoveTo(5, 3), 3);
  assert.equal(pageToMoveTo(1, 1), null);
  assert.equal(pageToMoveTo(2, 3), null);
});

test("상품이 하나도 없어 전체 쪽 수가 0이어도 1쪽에 머문다", () => {
  assert.equal(pageToMoveTo(1, 0), null);
  assert.equal(pageToMoveTo(2, 0), 1);
});
