// Notion API 명세 기준 임시 타입.
// 백엔드 단어장 API(WORD-9)가 머지되면 schema.d.ts를 다시 생성하고
// components["schemas"]의 타입으로 교체한다.

export type WordDto = {
  id: number;
  name: string;
  meaning: string;
  partOfSpeech: string;
};

export type VocabularyDto = {
  id: number;
  word: WordDto;
  isMemorized: boolean;
  createdAt: string;
};

export type PageDto<T> = {
  content: T[];
  pageable: {
    pageNumber: number;
    pageSize: number;
    totalElements: number;
    totalPages: number;
  };
};

export type RsDataError = {
  resultCode: string;
  msg: string;
};

// openapi-fetch 응답과 같은 모양. 실제 API로 바꿀 때 호출부를 그대로 둘 수 있다.
export type ApiResult<T> =
  { data: T; error?: undefined } | { data?: undefined; error: RsDataError };
