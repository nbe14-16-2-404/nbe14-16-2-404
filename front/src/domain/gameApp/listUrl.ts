// 공개 게임 목록(/game-apps)의 검색어와 쪽 번호를 주소에 쓰고 읽는다.
// 주소에 두어야 새로고침하거나, 상세에 갔다 돌아와도 보던 결과가 남는다.

// 게임 이름의 최대 길이와 같다. 더 긴 검색어는 서버가 400으로 거절한다.
export const GAME_KW_MAX_LENGTH = 40;
// 서버가 받는 가장 큰 쪽 번호
const MAX_PAGE = 1000;

// 게임 목록에서 상세로 들어갈 때 쓰는 주소. 상세 화면이 이 표시를 보고 돌아가기 링크를 목록으로 건다.
export const FROM_LIST = "list";

// 검색어가 없거나 1쪽이면 주소에서 뺀다.
const toParams = (kw: string, page: number) => ({
  ...(kw && { kw }),
  ...(page > 1 && { page: String(page) }),
});

export const gameListUrl = (kw = "", page = 1) => {
  const query = new URLSearchParams(toParams(kw, page)).toString();

  return query ? `/game-apps?${query}` : "/game-apps";
};

export const gameAppUrl = (gameId: number) => `/game-apps/${gameId}`;

export const gameAppUrlFromList = (gameId: number, kw: string, page: number) =>
  `${gameAppUrl(gameId)}?${new URLSearchParams({ from: FROM_LIST, ...toParams(kw, page) })}`;

// 주소를 직접 고쳐 넣은 값도 서버가 받을 수 있게 맞춘다. 긴 검색어는 자르고, 잘못된 쪽 번호는 1쪽으로 본다.
export const readGameListParams = (params: {
  get(name: string): string | null;
}) => {
  const page = Number(params.get("page"));

  return {
    kw: (params.get("kw") ?? "").trim().slice(0, GAME_KW_MAX_LENGTH),
    page: Number.isInteger(page) && page >= 1 && page <= MAX_PAGE ? page : 1,
  };
};
