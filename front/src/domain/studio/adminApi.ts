// 운영자용 게임 관리 API 호출 (/api/v1/adm/game-apps). 운영자가 아니면 서버가 403으로 거절한다.
import { type GameAppDto, type GameAppPage, call } from "@/domain/studio/api";
import client from "@/global/backend/client";

// GET /api/v1/adm/game-apps — hidden이 false면 공개 중인 게임, true면 비공개 처리한 게임
export function getGamesForAdmin(
  hidden: boolean,
  page: number,
  pageSize: number,
) {
  return call<GameAppPage>(() =>
    client.GET("/api/v1/adm/game-apps", {
      params: { query: { hidden, page, pageSize } },
    }),
  );
}

// GET /api/v1/adm/game-apps/unpublished — 제작자가 공개를 내린 게임
export function getUnpublishedGamesForAdmin(page: number, pageSize: number) {
  return call<GameAppPage>(() =>
    client.GET("/api/v1/adm/game-apps/unpublished", {
      params: { query: { page, pageSize } },
    }),
  );
}

// POST /api/v1/adm/game-apps/{id}/hide
export function hideGame(id: number) {
  return call<GameAppDto>(() =>
    client.POST("/api/v1/adm/game-apps/{id}/hide", {
      params: { path: { id } },
    }),
  );
}

// POST /api/v1/adm/game-apps/{id}/unhide
export function unhideGame(id: number) {
  return call<GameAppDto>(() =>
    client.POST("/api/v1/adm/game-apps/{id}/unhide", {
      params: { path: { id } },
    }),
  );
}
