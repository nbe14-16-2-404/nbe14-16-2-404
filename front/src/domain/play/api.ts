// 플레이 화면이 쓰는 API 호출.
import { call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type WsTicketDto = components["schemas"]["WsTicketDto"];

export const playUrl = (gameId: number) => `/play/${gameId}`;

// POST /api/v1/ws-tickets — 웹소켓 입장권(30초, 1회용). 연결할 때마다 새로 받는다.
// 로그인하지 않았으면 401-1, 남의 게임을 테스트 플레이하려고 하면 403-3.
export function issuePlayTicket(gameAppId: number, draft: boolean) {
  return call<WsTicketDto>(() =>
    client.POST("/api/v1/ws-tickets", { body: { gameAppId, draft } }),
  );
}

// 웹소켓은 백엔드에 직접 연결한다. Vercel의 rewrites는 웹소켓을 넘겨 주지 않는다.
// 그래서 로그인 쿠키가 실리지 않고, 대신 입장권으로 누구인지 알린다.
export function playSocketUrl(ticket: string) {
  const base = process.env.NEXT_PUBLIC_API_BASE_URL!.replace(/\/+$/, "");
  // http → ws, https → wss
  return `${base.replace(/^http/, "ws")}/ws/play?ticket=${encodeURIComponent(ticket)}`;
}
