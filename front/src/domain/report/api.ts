// 게임 신고 API 호출. 신고는 로그인한 회원이, 조회와 처리는 운영자만 할 수 있다(아니면 서버가 403으로 거절한다).
import { type GameAppDto, type GameAppPage, call } from "@/domain/studio/api";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type Schemas = components["schemas"];

export type GameReportReason = Schemas["GameReportReqBody"]["reason"];
export type GameReportDto = Schemas["GameReportDto"];
export type GameReportPage = Schemas["PageDtoGameReportDto"];

/** 처리되지 않은 신고가 있는 게임 */
export type ReportedGameDto = Omit<Schemas["ReportedGameDto"], "game"> & {
  game: GameAppDto;
};

export type ReportedGamePage = Omit<GameAppPage, "content"> & {
  content: ReportedGameDto[];
};

// 화면에 보여 주는 순서대로
export const REPORT_REASONS: Record<GameReportReason, string> = {
  INAPPROPRIATE: "부적절한 내용",
  HARASSMENT: "괴롭힘·혐오",
  PRIVACY: "개인정보 노출",
  SPAM: "도배·사기",
  BROKEN: "제대로 동작하지 않음",
  OTHER: "기타",
};

// 서버(GameReport.MAX_DETAIL_CHARS)와 같다.
export const REPORT_DETAIL_MAX_LENGTH = 500;

// POST /api/v1/game-apps/{id}/reports. 이미 신고한 게임이면 이유와 내용이 바뀐다.
export function reportGame(
  id: number,
  reason: GameReportReason,
  detail: string,
) {
  return call<null>(() =>
    client.POST("/api/v1/game-apps/{id}/reports", {
      params: { path: { id } },
      body: { reason, detail },
    }),
  );
}

// GET /api/v1/adm/game-apps/reported. 최근에 신고된 순
export function getReportedGames(page: number, pageSize: number) {
  return call<ReportedGamePage>(() =>
    client.GET("/api/v1/adm/game-apps/reported", {
      params: { query: { page, pageSize } },
    }),
  );
}

// GET /api/v1/adm/game-apps/{id}/reports. 처리되지 않은 신고만, 최근에 신고한 순
export function getGameReports(id: number, page: number, pageSize: number) {
  return call<GameReportPage>(() =>
    client.GET("/api/v1/adm/game-apps/{id}/reports", {
      params: { path: { id }, query: { page, pageSize } },
    }),
  );
}

// POST /api/v1/adm/game-apps/{id}/reports/resolve
// seenUntil은 본 신고 중 가장 나중 것의 reportedAt. 서버가 준 글자 그대로 보낸다(Date로 바꾸면 마이크로초가 사라진다).
export function resolveGameReports(id: number, seenUntil: string) {
  return call<Schemas["GameReportResolveResBody"]>(() =>
    client.POST("/api/v1/adm/game-apps/{id}/reports/resolve", {
      params: { path: { id } },
      body: { seenUntil },
    }),
  );
}
