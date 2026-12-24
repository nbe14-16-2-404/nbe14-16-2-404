// 공개 게임(회원이 만들어 발행한 게임) 둘러보기용 API 호출. 최근 플레이한 게임만 빼고 로그인 없이 부를 수 있다.
// 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 게임 정보의 모양과 응답 처리(call)는 게임 제작 쪽(domain/studio/api.ts)과 같아서 그대로 가져다 쓴다.
import { type GameAppDto, type GameAppPage, call } from "@/domain/studio/api";
import client from "@/global/backend/client";

export type { GameAppDto };
export * from "@/domain/gameApp/listUrl";

export type PublicGameAppDto = GameAppDto & {
  // 지금 공개 방에서 플레이 중인 회원 수
  playingCount: number;
};

export type PublicGameAppPage = Omit<GameAppPage, "content"> & {
  content: PublicGameAppDto[];
};

// GET /api/v1/game-apps. 발행된 게임만, 최근 발행 순. kw가 있으면 이름에 그 말이 들어간 게임만 받는다.
export function getPublicGames(page: number, pageSize: number, kw = "") {
  return call<PublicGameAppPage>(() =>
    client.GET("/api/v1/game-apps", {
      params: { query: { kw, page, pageSize } },
    }),
  );
}

// GET /api/v1/game-apps/recent. 내가 플레이한 공개 게임을 마지막 플레이 시각 순으로 6개까지. 로그인해야 부를 수 있다.
export function getRecentGames() {
  return call<PublicGameAppDto[]>(() => client.GET("/api/v1/game-apps/recent"));
}

// GET /api/v1/game-apps/{id}. 발행 전이거나 비공개인 게임은 404-1.
export function getPublicGame(id: number) {
  return call<PublicGameAppDto>(() =>
    client.GET("/api/v1/game-apps/{id}", { params: { path: { id } } }),
  );
}

// 발행한 날. 공개 목록·상세에 나오는 게임은 모두 발행된 게임이지만, 타입에서는 null일 수 있어 함께 처리한다.
export const formatPublishedAt = (game: GameAppDto) =>
  game.publishedAt
    ? new Date(game.publishedAt).toLocaleDateString("ko-KR")
    : "";
