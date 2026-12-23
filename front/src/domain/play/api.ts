// 플레이 화면이 쓰는 API 호출.
import { call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

import type { PurchaseOffer } from "./messages";

type WsTicketDto = components["schemas"]["WsTicketDto"];

type PurchaseDto = components["schemas"]["PurchaseDto"];

export const playUrl = (gameId: number) => `/play/${gameId}`;

// POST /api/v1/ws-tickets — 웹소켓 입장권(30초, 1회용). 연결할 때마다 새로 받는다.
// 로그인하지 않았으면 401-1, 남의 게임을 테스트 플레이하려고 하면 403-3.
// roomId(같이 하기)를 넣으면 친구가 있는 그 방으로 들어가는 입장권을 준다. 친구가 없으면 403-5, 꽉 찼으면 409-7.
export function issuePlayTicket(
  gameAppId: number,
  draft: boolean,
  roomId: string | null = null,
) {
  // 생성된 타입(schema.d.ts)에 아직 roomId가 없어서 직접 넓혀 둔다
  const body = { gameAppId, draft, ...(roomId ? { roomId } : {}) } as {
    gameAppId: number;
    draft: boolean;
  };

  return call<WsTicketDto>(() => client.POST("/api/v1/ws-tickets", { body }));
}

// 같이 하기: 친구가 있는 방으로 들어가는 플레이 화면 주소
export const playWithFriendUrl = (gameId: number, roomId: string) =>
  `/play/${gameId}?room=${encodeURIComponent(roomId)}`;

// POST /api/v1/purchases — 게임 안 상품을 산다. 같은 키로 다시 보내면 한 번만 처리한다.
// 잔액이 부족하면 400-8, 자기 게임의 상품이면 403-6, 이미 가진 상품이면 409-10.
export function purchaseProduct(
  { buyerId, productId }: PurchaseOffer,
  idempotencyKey: string,
) {
  return call<PurchaseDto>(async () => {
    // 플레이 중에 다른 탭에서 계정을 바꿨으면 그 계정의 코인으로 사게 되므로 막는다.
    const me = await client.GET("/api/v1/members/me");
    if (!me.data) return { error: me.error };
    if (me.data.id !== buyerId)
      return {
        error: {
          msg: "플레이 중인 계정과 로그인한 계정이 달라요. 게임에 다시 들어와 주세요.",
        },
      };

    return client.POST("/api/v1/purchases", {
      params: { header: { "Idempotency-Key": idempotencyKey } },
      body: { productId },
    });
  });
}

// 웹소켓은 백엔드에 직접 연결한다. Vercel의 rewrites는 웹소켓을 넘겨 주지 않는다.
// 그래서 로그인 쿠키가 실리지 않고, 대신 입장권으로 누구인지 알린다.
export function playSocketUrl(ticket: string) {
  const base = process.env.NEXT_PUBLIC_API_BASE_URL!.replace(/\/+$/, "");
  // http → ws, https → wss
  return `${base.replace(/^http/, "ws")}/ws/play?ticket=${encodeURIComponent(ticket)}`;
}
