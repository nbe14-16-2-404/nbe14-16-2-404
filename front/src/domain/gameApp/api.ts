// 공개 게임(회원이 만들어 발행한 게임) 둘러보기용 API 호출. 로그인 없이 부를 수 있다.
// 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 게임 정보의 모양과 응답 처리(call)는 게임 제작 쪽(domain/studio/api.ts)과 같아서 그대로 가져다 쓴다.
import { type GameAppDto, type GameAppPage, call } from "@/domain/studio/api";
import client from "@/global/backend/client";

export type { GameAppDto, GameAppPage };

// GET /api/v1/game-apps. 발행된 게임만, 최근 발행 순.
export function getPublicGames(page: number, pageSize: number) {
  return call<GameAppPage>(() =>
    client.GET("/api/v1/game-apps", {
      params: { query: { page, pageSize } },
    }),
  );
}

// GET /api/v1/game-apps/{id}. 발행 전이거나 비공개인 게임은 404-1.
export function getPublicGame(id: number) {
  return call<GameAppDto>(() =>
    client.GET("/api/v1/game-apps/{id}", { params: { path: { id } } }),
  );
}

export const gameAppUrl = (gameId: number) => `/game-apps/${gameId}`;

// 플레이 화면 주소
export const playUrl = (gameId: number) => `/play/${gameId}`;

// 발행한 날. 공개 목록·상세에 나오는 게임은 모두 발행된 게임이지만, 타입에서는 null일 수 있어 함께 처리한다.
export const formatPublishedAt = (game: GameAppDto) =>
  game.publishedAt
    ? new Date(game.publishedAt).toLocaleDateString("ko-KR")
    : "";
