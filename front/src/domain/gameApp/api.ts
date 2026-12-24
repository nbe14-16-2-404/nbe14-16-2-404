// 공개 게임(회원이 만들어 발행한 게임) 둘러보기용 API 호출. 로그인 없이 부를 수 있다.
// 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 게임 정보의 모양과 응답 처리(call)는 게임 제작 쪽(domain/studio/api.ts)과 같아서 그대로 가져다 쓴다.
import { type GameAppDto, type GameAppPage, call } from "@/domain/studio/api";
import client from "@/global/backend/client";

export type { GameAppDto };

export type PublicGameAppDto = GameAppDto & {
  // 지금 공개 방에서 플레이 중인 회원 수
  playingCount: number;
};

export type PublicGameAppPage = Omit<GameAppPage, "content"> & {
  content: PublicGameAppDto[];
};

// 게임 이름의 최대 길이와 같다. 더 긴 검색어는 서버가 400으로 거절한다.
export const GAME_KW_MAX_LENGTH = 40;

// GET /api/v1/game-apps. 발행된 게임만, 최근 발행 순. kw가 있으면 이름에 그 말이 들어간 게임만 받는다.
export function getPublicGames(page: number, pageSize: number, kw = "") {
  return call<PublicGameAppPage>(() =>
    client.GET("/api/v1/game-apps", {
      params: { query: { kw, page, pageSize } },
    }),
  );
}

// GET /api/v1/game-apps/{id}. 발행 전이거나 비공개인 게임은 404-1.
export function getPublicGame(id: number) {
  return call<PublicGameAppDto>(() =>
    client.GET("/api/v1/game-apps/{id}", { params: { path: { id } } }),
  );
}

export const gameAppUrl = (gameId: number) => `/game-apps/${gameId}`;

// 게임 목록에서 상세로 들어갈 때 쓰는 주소. 상세 화면이 이 표시를 보고 돌아가기 링크를 목록으로 건다.
export const FROM_LIST = "list";

// 검색어를 함께 넘겨, 돌아갈 때 검색 결과로 가게 한다.
export const gameAppUrlFromList = (gameId: number, kw: string) =>
  `${gameAppUrl(gameId)}?${new URLSearchParams({ from: FROM_LIST, ...(kw && { kw }) })}`;

// 게임 목록 주소. 검색어를 주소에 두어, 새로고침하거나 뒤로 가도 남는다.
export const gameListUrl = (kw: string) =>
  kw ? `/game-apps?${new URLSearchParams({ kw })}` : "/game-apps";

// 발행한 날. 공개 목록·상세에 나오는 게임은 모두 발행된 게임이지만, 타입에서는 null일 수 있어 함께 처리한다.
export const formatPublishedAt = (game: GameAppDto) =>
  game.publishedAt
    ? new Date(game.publishedAt).toLocaleDateString("ko-KR")
    : "";
