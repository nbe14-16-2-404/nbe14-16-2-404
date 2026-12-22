// 친구 API 호출 모음. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 응답의 RsData를 벗겨 data(성공) 또는 error(resultCode·msg)로 돌려준다.
import type {
  ApiResult,
  FriendCandidateDto,
  FriendDto,
  FriendRequestDto,
  PageDto,
  RsDataError,
} from "@/domain/friend/types";
import client from "@/global/backend/client";

type FetchResult<T> = {
  data?: { data: T };
  error?: unknown;
};

// 서버에 닿지 못했을 때 쓰는 코드. 서버가 주는 코드와 겹치지 않게 단어장 API(domain/vocabulary/api.ts)와 같은 값을 쓴다.
const NETWORK_ERROR: RsDataError = {
  resultCode: "503-0",
  msg: "서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.",
};

const toRsDataError = (error: unknown): RsDataError => {
  if (
    typeof error === "object" &&
    error !== null &&
    "resultCode" in error &&
    "msg" in error
  ) {
    return error as RsDataError;
  }

  return { resultCode: "500-0", msg: "요청을 처리하지 못했습니다." };
};

async function call<T>(
  request: () => Promise<FetchResult<unknown>>,
): Promise<ApiResult<T>> {
  try {
    const res = await request();

    if (res.error !== undefined || !res.data)
      return { error: toRsDataError(res.error) };

    // 생성된 타입은 null로 올 수 있는 필드를 모르므로, types.ts에 직접 적은 타입으로 읽는다.
    return { data: res.data.data as T };
  } catch {
    return { error: NETWORK_ERROR };
  }
}

// 응답 data가 없는 요청(수락·거절·삭제)용. 성공하면 data는 null이다.
async function callWithoutData(
  request: () => Promise<{ error?: unknown }>,
): Promise<ApiResult<null>> {
  try {
    const res = await request();

    if (res.error !== undefined) return { error: toRsDataError(res.error) };

    return { data: null };
  } catch {
    return { error: NETWORK_ERROR };
  }
}

// GET /api/v1/friends. 수락된 친구만, 닉네임 순.
export function getFriends(
  page: number,
  pageSize: number,
): Promise<ApiResult<PageDto<FriendDto>>> {
  return call(() =>
    client.GET("/api/v1/friends", { params: { query: { page, pageSize } } }),
  );
}

// GET /api/v1/friends/requests/received. 아직 수락하지 않은 받은 요청, 최근에 받은 순.
export function getReceivedRequests(
  page: number,
  pageSize: number,
): Promise<ApiResult<PageDto<FriendRequestDto>>> {
  return call(() =>
    client.GET("/api/v1/friends/requests/received", {
      params: { query: { page, pageSize } },
    }),
  );
}

// GET /api/v1/friends/requests/sent. 상대가 아직 수락하지 않은 보낸 요청, 최근에 보낸 순.
export function getSentRequests(
  page: number,
  pageSize: number,
): Promise<ApiResult<PageDto<FriendRequestDto>>> {
  return call(() =>
    client.GET("/api/v1/friends/requests/sent", {
      params: { query: { page, pageSize } },
    }),
  );
}

// GET /api/v1/friends/search?nickname=. 닉네임에 검색어가 들어간 회원(본인·운영 계정 제외). 검색어는 2~30자.
export function searchMembers(
  nickname: string,
  pageSize: number,
): Promise<ApiResult<PageDto<FriendCandidateDto>>> {
  return call(() =>
    client.GET("/api/v1/friends/search", {
      params: { query: { nickname: nickname.trim(), page: 1, pageSize } },
    }),
  );
}

// POST /api/v1/friends/requests. 성공하면 친구 요청 ID.
// 이미 친구면 409-3, 둘 사이에 요청이 이미 있으면 409-4.
export function requestFriend(memberId: number): Promise<ApiResult<number>> {
  return call(() =>
    client.POST("/api/v1/friends/requests", { body: { memberId } }),
  );
}

// POST /api/v1/friends/requests/{requestId}/accept. 받은 요청을 수락한다.
export function acceptRequest(requestId: number): Promise<ApiResult<null>> {
  return callWithoutData(() =>
    client.POST("/api/v1/friends/requests/{requestId}/accept", {
      params: { path: { requestId } },
    }),
  );
}

// POST /api/v1/friends/requests/{requestId}/reject. 받은 요청을 거절한다.
export function rejectRequest(requestId: number): Promise<ApiResult<null>> {
  return callWithoutData(() =>
    client.POST("/api/v1/friends/requests/{requestId}/reject", {
      params: { path: { requestId } },
    }),
  );
}

// DELETE /api/v1/friends/{friendshipId}. 친구를 삭제하거나, 보낸 요청을 취소한다.
export function deleteFriendship(
  friendshipId: number,
): Promise<ApiResult<null>> {
  return callWithoutData(() =>
    client.DELETE("/api/v1/friends/{friendshipId}", {
      params: { path: { friendshipId } },
    }),
  );
}
