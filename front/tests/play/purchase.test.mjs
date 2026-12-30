// 게임 안 상품 구매 요청. 실행: pnpm test
// 서버는 게임을 하던 회원이 누구인지 받지 않으므로, 계정이 바뀐 것은 이 함수만 막을 수 있다.
import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import { beforeEach, test } from "node:test";

// Node는 tsconfig의 "@/" 경로를 모른다
registerHooks({
  resolve: (specifier, context, nextResolve) =>
    nextResolve(
      specifier.startsWith("@/")
        ? new URL(`../../src/${specifier.slice(2)}.ts`, import.meta.url).href
        : specifier,
      context,
    ),
});
const { default: client } = await import("../../src/global/backend/client.ts");
const { getBuyerBalance, purchaseProduct } =
  await import("../../src/domain/play/api.ts");

const offer = { buyerId: 3, productId: 7, name: "검", price: 50 };
let me;
let purchases;

beforeEach(() => {
  purchases = [];
  client.GET = async () => me;
  client.POST = async (path, options) => {
    purchases.push([path, options.body, options.params.header]);
    return { data: { data: { id: 1 } } };
  };
});

test("로그인한 회원이 게임을 하던 회원과 다르면 구매를 요청하지 않는다", async () => {
  me = { data: { id: 4 } };

  const res = await purchaseProduct(offer, "key");

  assert.equal(res.ok, false);
  assert.match(res.msg, /계정이 달라요/);
  assert.deepEqual(purchases, []);
});

test("로그인이 풀렸으면 구매를 요청하지 않고 서버가 준 안내를 돌려준다", async () => {
  me = { error: { msg: "로그인 후 이용해 주세요.", resultCode: "401-1" } };

  const res = await purchaseProduct(offer, "key");

  assert.deepEqual(res, {
    ok: false,
    msg: "로그인 후 이용해 주세요.",
    resultCode: "401-1",
  });
  assert.deepEqual(purchases, []);
});

test("같은 회원이면 상품 번호와 멱등 키를 보내 구매한다", async () => {
  me = { data: { id: 3 } };

  const res = await purchaseProduct(offer, "key");

  assert.equal(res.ok, true);
  assert.deepEqual(purchases, [
    ["/api/v1/purchases", { productId: 7 }, { "Idempotency-Key": "key" }],
  ]);
});

test("구매 창의 잔액은 게임을 하던 회원의 것만 쓰고, 다른 계정이거나 불러오지 못하면 null이다", async () => {
  const wallet = (ownerId) => ({ data: { data: { ownerId, balance: 50 } } });

  client.GET = async () => wallet(3);
  assert.equal(await getBuyerBalance(offer.buyerId), 50);

  client.GET = async () => wallet(4);
  assert.equal(await getBuyerBalance(offer.buyerId), null);

  client.GET = async () => {
    throw new TypeError("연결 실패");
  };
  assert.equal(await getBuyerBalance(offer.buyerId), null);
});
