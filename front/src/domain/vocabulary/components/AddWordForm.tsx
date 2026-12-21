"use client";

import { useState } from "react";

import { searchWords } from "@/domain/vocabulary/api";
import SaveWordButton from "@/domain/vocabulary/components/SaveWordButton";
import type { PageDto, WordDto } from "@/domain/vocabulary/types";

// 검색 결과는 첫 쪽만 보여 준다. 더 많으면 검색어를 길게 쓰도록 안내한다.
const RESULT_SIZE = 20;
// 서버가 받는 검색어 최대 길이 (넘으면 400-1)
const KW_MAX_LENGTH = 20;

type Props = {
  // 단어를 새로 추가했을 때 부른다. 단어장 목록을 다시 불러오는 데 쓴다.
  onAdded: () => void;
};

// ⑤ 단어장 화면 위쪽의 "단어 검색해서 추가" (US-15)
// 검색어로 단어를 찾고, 결과마다 붙은 저장 버튼으로 단어장에 추가한다.
export default function AddWordForm({ onAdded }: Props) {
  const [kw, setKw] = useState("");
  const [isSearching, setIsSearching] = useState(false);
  // null이면 아직 검색하지 않은 상태
  const [results, setResults] = useState<PageDto<WordDto> | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // 검색할 때마다 늘린다. 결과 항목의 key에 섞어서, 같은 단어가 다시 나와도 저장 버튼 상태("저장됨")를 처음부터 다시 그리게 한다.
  // (단어장에서 지운 단어를 다시 검색하면 다시 추가할 수 있어야 한다.)
  const [searchCount, setSearchCount] = useState(0);

  const trimmedKw = kw.trim();

  const search = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!trimmedKw || isSearching) return;

    setIsSearching(true);
    setErrorMsg("");
    const res = await searchWords(trimmedKw, RESULT_SIZE);
    setIsSearching(false);
    setSearchCount((c) => c + 1);

    if (res.error) {
      setResults(null);
      setErrorMsg(res.error.msg);
      return;
    }

    setResults(res.data);
  };

  return (
    <section className="flex flex-col gap-2">
      <form onSubmit={search} className="flex gap-2">
        <input
          type="search"
          value={kw}
          onChange={(e) => setKw(e.target.value)}
          placeholder="단어 검색해서 추가"
          aria-label="단어장에 추가할 단어 검색"
          maxLength={KW_MAX_LENGTH}
          className="min-w-0 flex-grow rounded border px-3 py-1.5 disabled:bg-gray-50"
        />
        <button
          type="submit"
          disabled={!trimmedKw || isSearching}
          className="rounded border px-3 py-1.5 text-sm hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-40"
        >
          {isSearching ? "검색 중" : "검색"}
        </button>
      </form>

      {errorMsg && <p className="text-sm text-red-600">{errorMsg}</p>}

      {results && results.content.length === 0 && (
        <p className="text-sm text-gray-500">검색 결과가 없어요.</p>
      )}

      {results && results.content.length > 0 && (
        <ul className="divide-y rounded border">
          {results.content.map((word) => (
            <li
              key={`${searchCount}-${word.id}`}
              className="flex items-center gap-3 p-3"
            >
              <div className="min-w-0 flex-grow">
                <div className="font-bold">{word.name}</div>
                <div className="truncate text-sm text-gray-500">
                  {word.meaning}
                </div>
              </div>
              <SaveWordButton
                wordId={word.id}
                wordName={word.name}
                onSaved={onAdded}
              />
            </li>
          ))}
        </ul>
      )}

      {results && results.pageable.totalElements > results.content.length && (
        <p className="text-xs text-gray-500">
          결과가 많아 앞의 {results.content.length}개만 보여 줘요. 검색어를 더
          길게 써 보세요.
        </p>
      )}
    </section>
  );
}
