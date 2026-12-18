import type { components } from "@/global/backend/apiV1/schema";

// 백엔드 Swagger에서 생성한 타입(schema.d.ts)을 단어장 화면에서 쓰기 좋은 이름으로 다시 내보낸다.
type Schemas = components["schemas"];

export type WordDto = Schemas["WordDto"];

export type VocabularyDto = Schemas["VocabularyDto"];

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

// 단어가 이미 단어장에 있을 때 POST /api/v1/vocabularies가 돌려주는 resultCode
export const ALREADY_IN_VOCABULARY = "409-2";
