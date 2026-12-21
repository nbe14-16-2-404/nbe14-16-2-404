"use client";

import { useState } from "react";

import {
  WORD_SEARCH_DISABLED_REASON,
  searchWords,
} from "@/domain/vocabulary/api";
import SaveWordButton from "@/domain/vocabulary/components/SaveWordButton";
import type { WordDto } from "@/domain/vocabulary/types";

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
  const [results, setResults] = useState<WordDto[] | null>(null);
  const [errorMsg, setErrorMsg] = useState("");

  const disabledReason = WORD_SEARCH_DISABLED_REASON;
  const trimmedKw = kw.trim();

  const search = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!trimmedKw || isSearching) return;

    setIsSearching(true);
    setErrorMsg("");
    const res = await searchWords(trimmedKw);
    setIsSearching(false);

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
          disabled={!!disabledReason}
          className="min-w-0 flex-grow rounded border px-3 py-1.5 disabled:bg-gray-50"
        />
        <button
          type="submit"
          disabled={!!disabledReason || !trimmedKw || isSearching}
          className="rounded border px-3 py-1.5 text-sm hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-40"
        >
          {isSearching ? "검색 중" : "검색"}
        </button>
      </form>

      {disabledReason && (
        <p className="text-xs text-gray-500">{disabledReason}</p>
      )}

      {errorMsg && <p className="text-sm text-red-600">{errorMsg}</p>}

      {results && results.length === 0 && (
        <p className="text-sm text-gray-500">검색 결과가 없어요.</p>
      )}

      {results && results.length > 0 && (
        <ul className="divide-y rounded border">
          {results.map((word) => (
            <li key={word.id} className="flex items-center gap-3 p-3">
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
    </section>
  );
}
