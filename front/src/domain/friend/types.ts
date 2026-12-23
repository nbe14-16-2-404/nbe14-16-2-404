import type { components } from "@/global/backend/apiV1/schema";

type Schemas = components["schemas"];

export type PlayingGameDto = Schemas["PlayingGameDto"];

// 생성된 타입(schema.d.ts)은 모든 필드를 필수로 만들어서(--properties-required-by-default)
// null로 올 수 있는 필드를 모른다. 그런 필드는 여기서 직접 적는다.

// 친구 목록의 한 줄. 친구가 방에 들어가 있지 않으면 playingGame은 null이다.
// online은 친구가 지금 접속해 있는지다. (화면을 하나라도 열어 두면 true)
export type FriendDto = Omit<Schemas["FriendDto"], "playingGame" | "online"> & {
  online: boolean;
  playingGame: PlayingGameDto | null;
};

// 받은 요청·보낸 요청 목록의 한 줄. memberId·nickname은 상대 회원이다.
export type FriendRequestDto = Schemas["FriendRequestDto"];

// 회원 검색 결과에서 찾은 회원과 나의 관계
export type FriendRelation = Schemas["FriendCandidateDto"]["relation"];

// 회원 검색 결과의 한 줄. 나와 아무 관계가 없으면 friendshipId는 null이다.
export type FriendCandidateDto = Omit<
  Schemas["FriendCandidateDto"],
  "friendshipId"
> & {
  friendshipId: number | null;
};

export type PageDto<T> = {
  content: T[];
  pageable: Schemas["PageableDto"];
};

export type RsDataError = {
  resultCode: string;
  msg: string;
};

// 화면에서는 RsData를 벗긴 data만 쓴다. 실패하면 error에 resultCode·msg가 온다.
export type ApiResult<T> =
  { data: T; error?: undefined } | { data?: undefined; error: RsDataError };

// 서버가 받는 회원 검색어 길이 (앞뒤 공백을 뺀 길이. 벗어나면 400-1)
export const NICKNAME_KW_MIN_LENGTH = 2;
export const NICKNAME_KW_MAX_LENGTH = 30;
