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

// GET /api/v1/words?kw= (회원만). 검색어가 이름에 든 단어를 찾는다. 검색어와 같은 단어가 맨 앞에 온다.
export function searchWords(
  kw: string,
  pageSize: number,
): Promise<ApiResult<PageDto<WordDto>>> {
  return call(() =>
    client.GET("/api/v1/words", {
      params: { query: { kw: kw.trim(), page: 1, pageSize } },
    }),
  );
}

// GET /api/v1/vocabularies/saved-word-ids (회원만). wordIds 중 내 단어장에 있는 단어의 ID. 한 번에 200개까지.
export function getSavedWordIds(
  wordIds: number[],
): Promise<ApiResult<number[]>> {
  return call(() =>
    client.GET("/api/v1/vocabularies/saved-word-ids", {
      params: { query: { wordIds } },
    }),
  );
}
