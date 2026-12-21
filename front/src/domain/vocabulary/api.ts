// 단어장 API 호출 모음. 화면 컴포넌트는 client를 직접 쓰지 않고 이 함수들만 쓴다.
// 응답의 RsData를 벗겨 data(성공) 또는 error(resultCode·msg)로 돌려준다.
import type {
  ApiResult,
  PageDto,
  RsDataError,
  VocabularyDto,
  WordDto,
} from "@/domain/vocabulary/types";
import client from "@/global/backend/client";

export type GetVocabulariesParams = {
  page: number;
  pageSize: number;
  isMemorized?: boolean;
  kw?: string;
};

type FetchResult<T> = {
  data?: { data: T };
  error?: unknown;
};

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
  request: () => Promise<FetchResult<T>>,
): Promise<ApiResult<T>> {
  try {
    const res = await request();

    if (res.error !== undefined || !res.data)
      return { error: toRsDataError(res.error) };

    return { data: res.data.data };
  } catch {
    return { error: NETWORK_ERROR };
  }
}

// GET /api/v1/vocabularies
export function getVocabularies(
  params: GetVocabulariesParams,
): Promise<ApiResult<PageDto<VocabularyDto>>> {
  return call(() =>
    client.GET("/api/v1/vocabularies", {
      params: {
        query: {
          page: params.page,
          pageSize: params.pageSize,
          isMemorized: params.isMemorized,
          kw: params.kw?.trim() || undefined,
        },
      },
    }),
  );
}

// POST /api/v1/vocabularies (이미 있으면 409-2)
export function addVocabulary(
  wordId: number,
): Promise<ApiResult<VocabularyDto>> {
  return call(() => client.POST("/api/v1/vocabularies", { body: { wordId } }));
}

// PATCH /api/v1/vocabularies/{id}
export function modifyVocabulary(
  vocabularyId: number,
  isMemorized: boolean,
): Promise<ApiResult<VocabularyDto>> {
  return call(() =>
    client.PATCH("/api/v1/vocabularies/{id}", {
      params: { path: { id: vocabularyId } },
      body: { isMemorized },
    }),
  );
}

// DELETE /api/v1/vocabularies/{id}
export function deleteVocabulary(
  vocabularyId: number,
): Promise<ApiResult<null>> {
  return call(async () => {
    const res = await client.DELETE("/api/v1/vocabularies/{id}", {
      params: { path: { id: vocabularyId } },
    });

    return res.error !== undefined
      ? { error: res.error }
      : { data: { data: null } };
  });
}

// TODO(WORD-42 머지 후): 단어 검색 API(GET /api/v1/words?kw=, 응답 data는 WordDto 목록)가 dev에 들어오면
// 1. 백엔드를 띄워 schema.d.ts를 다시 만든다.
// 2. 아래 함수 본문을 다음으로 바꾼다.
//      return call(() => client.GET("/api/v1/words", { params: { query: { kw: kw.trim() } } }));
// 3. WORD_SEARCH_DISABLED_REASON을 지운다. (지우면 AddWordForm의 import가 깨지므로 막는 코드도 함께 지우게 된다.)
export const WORD_SEARCH_DISABLED_REASON =
  "단어 검색이 연결되면 직접 추가할 수 있어요.";

// GET /api/v1/words?kw= (회원만)
export async function searchWords(kw: string): Promise<ApiResult<WordDto[]>> {
  void kw;
  return {
    error: { resultCode: "501-0", msg: WORD_SEARCH_DISABLED_REASON },
  };
}
