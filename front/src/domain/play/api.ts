// 플레이 화면이 쓰는 API 호출.
import { call } from "@/domain/studio/api";
import { getWallet } from "@/domain/wallet/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

import type { PurchaseOffer } from "./messages";

type WsTicketDto = components["schemas"]["WsTicketDto"];
type WsTicketReqBody = components["schemas"]["WsTicketReqBody"];
export type PrivateRoomDto = components["schemas"]["PrivateRoomDto"];

type PurchaseDto = components["schemas"]["PurchaseDto"];

export const playUrl = (gameId: number) => `/play/${gameId}`;

// POST /api/v1/ws-tickets — 웹소켓 입장권(30초, 1회용). 연결할 때마다 새로 받는다.
// 로그인하지 않았으면 401-1, 남의 게임을 테스트 플레이하려고 하면 403-3.
// roomId(같이 하기)를 넣으면 친구가 있는 그 방으로 들어가는 입장권을 준다. 친구가 없으면 403-5, 꽉 찼으면 409-7.
// roomCode(비공개 방)를 넣으면 그 비공개 방으로 들어가는 입장권을 준다. 코드가 틀렸거나 방이 닫혔으면 404-1, 꽉 찼으면 409-7.
export function issuePlayTicket(
  gameAppId: number,
  draft: boolean,
  roomId: string | null = null,
  roomCode: string | null = null,
) {
  // 생성된 타입은 모든 필드를 필수로 만들지만(--properties-required-by-default), 서버는 roomId·roomCode 없이도 받는다.
  const body: Partial<WsTicketReqBody> = {
    gameAppId,
    draft,
    ...(roomId ? { roomId } : {}),
    ...(roomCode ? { roomCode } : {}),
  };

  return call<WsTicketDto>(() =>
    client.POST("/api/v1/ws-tickets", { body: body as WsTicketReqBody }),
  );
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

// 구매 창에 보여 줄 잔액. 불러오지 못했거나 다른 탭에서 계정을 바꿨으면 null.
// 다른 계정의 잔액을 보여 주면 그 계정으로 충전하게 된다.
export async function getBuyerBalance(buyerId: number) {
  const res = await getWallet();
  return res.ok && res.data.ownerId === buyerId ? res.data.balance : null;
}

// 수업용 비공개 방: 방 코드로 들어가는 플레이 화면 주소. 선생님이 이 링크나 코드를 학생들에게 나눠 준다.
export const playPrivateRoomUrl = (gameId: number, roomCode: string) =>
  `/play/${gameId}?code=${encodeURIComponent(roomCode)}`;

// 방 코드: 0·O·1·I·L을 뺀 글자 6자리. 서버는 대소문자를 가리지 않지만, 보여 줄 때와 주소에는 대문자로 쓴다.
export const ROOM_CODE_LENGTH = 6;
export const normalizeRoomCode = (raw: string) =>
  raw.replace(/\s+/g, "").toUpperCase();

// POST /api/v1/game-apps/{gameAppId}/rooms — 수업용 비공개 방 만들기. 로그인한 회원이면 누구나 만들 수 있다.
// 발행된 공개 게임이 아니면 404-1. 같은 게임에 이미 만든 방이 열려 있으면 그 방과 코드를 다시 준다.
export function createPrivateRoom(gameAppId: number) {
  return call<PrivateRoomDto>(() =>
    client.POST("/api/v1/game-apps/{gameAppId}/rooms", {
      params: { path: { gameAppId } },
    }),
  );
}

// 웹소켓은 백엔드에 직접 연결한다. Vercel의 rewrites는 웹소켓을 넘겨 주지 않는다.
// 그래서 로그인 쿠키가 실리지 않고, 대신 입장권으로 누구인지 알린다.
export function playSocketUrl(ticket: string) {
  const base = process.env.NEXT_PUBLIC_API_BASE_URL!.replace(/\/+$/, "");
  // http → ws, https → wss
  return `${base.replace(/^http/, "ws")}/ws/play?ticket=${encodeURIComponent(ticket)}`;
}
