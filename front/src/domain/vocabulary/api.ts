// 단어장 API 호출 모음.
// 지금은 백엔드(WORD-9)가 없어서 메모리 목업으로 동작한다.
// 백엔드가 머지되면 이 파일의 함수 본문만 client.GET/POST/PATCH/DELETE 호출로 바꾼다.
import type {
  ApiResult,
  PageDto,
  VocabularyDto,
  WordDto,
} from "@/domain/vocabulary/types";

export type GetVocabulariesParams = {
  page: number;
  pageSize: number;
  isMemorized?: boolean;
  kw?: string;
};

// ---- 목업 데이터 (WORD-9 머지 후 삭제) ----
const mockWords: WordDto[] = [
  { id: 1, name: "사과", meaning: "사과나무의 열매.", partOfSpeech: "명사" },
  {
    id: 2,
    name: "과일",
    meaning: "사람이 먹을 수 있는 나무 따위의 열매.",
    partOfSpeech: "명사",
  },
  {
    id: 3,
    name: "일기",
    meaning: "날마다 그날그날 겪은 일이나 생각, 느낌 따위를 적는 개인의 기록.",
    partOfSpeech: "명사",
  },
  {
    id: 4,
    name: "기차",
    meaning: "기관차에 여객차나 화물차를 연결하여 궤도 위를 운행하는 차량.",
    partOfSpeech: "명사",
  },
  {
    id: 5,
    name: "차례",
    meaning:
      "순서 있게 구분하여 벌여 나가는 관계. 또는 그 구분에 따라 각각에게 돌아오는 기회.",
    partOfSpeech: "명사",
  },
  { id: 6, name: "어의", meaning: "말이나 글의 뜻.", partOfSpeech: "명사" },
  { id: 7, name: "의미", meaning: "말이나 글의 뜻.", partOfSpeech: "명사" },
  {
    id: 8,
    name: "미소",
    meaning: "소리 없이 빙긋이 웃음. 또는 그런 웃음.",
    partOfSpeech: "명사",
  },
  {
    id: 9,
    name: "소나무",
    meaning: "소나뭇과의 상록 침엽 교목.",
    partOfSpeech: "명사",
  },
  {
    id: 10,
    name: "무지개",
    meaning:
      "공중에 떠 있는 물방울이 햇빛을 받아 나타나는, 반원 모양의 일곱 빛깔의 줄.",
    partOfSpeech: "명사",
  },
  {
    id: 11,
    name: "개나리",
    meaning: "물푸레나뭇과의 낙엽 활엽 관목. 이른 봄에 노란 꽃이 핀다.",
    partOfSpeech: "명사",
  },
  {
    id: 12,
    name: "리본",
    meaning: "끈이나 띠 모양의 장식품.",
    partOfSpeech: "명사",
  },
];

let mockVocabularies: VocabularyDto[] = mockWords
  .slice(0, 9)
  .map((word, i) => ({
    id: i + 1,
    word,
    isMemorized: i % 3 === 0,
    createdAt: new Date(Date.UTC(2026, 11, 17, 9, i)).toISOString(),
  }));
let mockNextId = mockVocabularies.length + 1;

const delay = () => new Promise((resolve) => setTimeout(resolve, 200));
// ---- 목업 끝 ----

// GET /api/v1/vocabularies
export async function getVocabularies(
  params: GetVocabulariesParams,
): Promise<ApiResult<PageDto<VocabularyDto>>> {
  await delay();

  const kw = params.kw?.trim();
  const filtered = mockVocabularies
    .filter(
      (v) =>
        params.isMemorized === undefined ||
        v.isMemorized === params.isMemorized,
    )
    .filter((v) => !kw || v.word.name.includes(kw))
    .sort((a, b) => b.id - a.id); // 최근 저장 순

  const start = (params.page - 1) * params.pageSize;

  return {
    data: {
      content: filtered.slice(start, start + params.pageSize),
      pageable: {
        pageNumber: params.page,
        pageSize: params.pageSize,
        totalElements: filtered.length,
        totalPages: Math.ceil(filtered.length / params.pageSize),
      },
    },
  };
}

// POST /api/v1/vocabularies
export async function addVocabulary(
  wordId: number,
): Promise<ApiResult<VocabularyDto>> {
  await delay();

  if (mockVocabularies.some((v) => v.word.id === wordId)) {
    return {
      error: { resultCode: "409-2", msg: "이미 단어장에 있는 단어입니다." },
    };
  }

  const word = mockWords.find((w) => w.id === wordId);
  if (!word) {
    return {
      error: { resultCode: "404-1", msg: "해당 데이터가 존재하지 않습니다." },
    };
  }

  const vocabulary: VocabularyDto = {
    id: mockNextId++,
    word,
    isMemorized: false,
    createdAt: new Date().toISOString(),
  };
  mockVocabularies = [...mockVocabularies, vocabulary];

  return { data: vocabulary };
}

// PATCH /api/v1/vocabularies/:vocabularyId
export async function modifyVocabulary(
  vocabularyId: number,
  isMemorized: boolean,
): Promise<ApiResult<VocabularyDto>> {
  await delay();

  const target = mockVocabularies.find((v) => v.id === vocabularyId);
  if (!target) {
    return {
      error: { resultCode: "404-1", msg: "해당 데이터가 존재하지 않습니다." },
    };
  }

  const modified = { ...target, isMemorized };
  mockVocabularies = mockVocabularies.map((v) =>
    v.id === vocabularyId ? modified : v,
  );

  return { data: modified };
}

// DELETE /api/v1/vocabularies/:vocabularyId
export async function deleteVocabulary(
  vocabularyId: number,
): Promise<ApiResult<null>> {
  await delay();

  mockVocabularies = mockVocabularies.filter((v) => v.id !== vocabularyId);

  return { data: null };
}

// GET /api/v1/words?kw= (B 담당 API)
export async function searchWords(kw: string): Promise<ApiResult<WordDto[]>> {
  await delay();

  const trimmed = kw.trim();

  return { data: mockWords.filter((w) => w.name.includes(trimmed)) };
}
