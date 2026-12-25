// 상점(상품 목록·구매) API 호출. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
import { call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type Schemas = components["schemas"];

export type ShopProductDto = Schemas["ShopProductDto"];

export type ShopProductPage = Schemas["PageDtoShopProductDto"];

export type PurchaseDto = Schemas["PurchaseDto"];

// GET /api/v1/products. 플랫폼 상품이 먼저, 그 안에서는 최근에 등록한 순.
export function getProducts(page: number, pageSize: number) {
  return call<ShopProductPage>(() =>
    client.GET("/api/v1/products", {
      params: { query: { page, pageSize } },
    }),
  );
}

// POST /api/v1/purchases. 같은 키로 다시 보내면 한 번만 처리한다.
// 잔액이 부족하면 400-8, 자기 게임의 상품이면 403-6, 이미 가진 상품이면 409-10,
// 그사이 게임이 내려갔거나 없는 상품이면 404-1.
export function purchase(productId: number, idempotencyKey: string) {
  return call<PurchaseDto>(() =>
    client.POST("/api/v1/purchases", {
      params: { header: { "Idempotency-Key": idempotencyKey } },
      body: { productId },
    }),
  );
}
