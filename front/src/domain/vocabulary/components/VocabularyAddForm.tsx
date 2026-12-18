"use client";

import { useState } from "react";

import { addVocabulary, searchWords } from "@/domain/vocabulary/api";
import { ALREADY_IN_VOCABULARY, type WordDto } from "@/domain/vocabulary/types";

type Props = {
  onAdded: () => void;
};

// 단어를 검색해서 단어장에 추가한다. (GET /words?kw= → POST /vocabularies)
export default function VocabularyAddForm({ onAdded }: Props) {
  const [kw, setKw] = useState("");
  const [results, setResults] = useState<WordDto[] | null>(null);
  const [message, setMessage] = useState("");
  const [isSearching, setIsSearching] = useState(false);
  const [addingWordId, setAddingWordId] = useState<number | null>(null);

  const search = async (e: React.FormEvent) => {
    e.preventDefault();

    if (kw.trim().length === 0) {
      setMessage("검색할 단어를 입력해 주세요.");
      return;
    }

    setIsSearching(true);
    setMessage("");
    const res = await searchWords(kw);
    setIsSearching(false);

    if (res.error) {
      setMessage(res.error.msg);
      return;
    }

    setResults(res.data);
    if (res.data.length === 0) setMessage("검색 결과가 없습니다.");
  };

  const add = async (word: WordDto) => {
    setAddingWordId(word.id);
    const res = await addVocabulary(word.id);
    setAddingWordId(null);

    if (res.error) {
      setMessage(
        res.error.resultCode === ALREADY_IN_VOCABULARY
          ? `'${word.name}'은(는) 이미 단어장에 있어요.`
          : res.error.msg,
      );
      return;
    }

    setMessage(`'${word.name}'을(를) 단어장에 추가했어요.`);
    setResults(null);
    setKw("");
    onAdded();
  };

  return (
    <div className="flex flex-col gap-2">
      <form onSubmit={search} className="flex gap-2">
        <input
          type="text"
          value={kw}
          onChange={(e) => setKw(e.target.value)}
          placeholder="단어 검색해서 추가"
          className="flex-1 border rounded px-3 py-2"
          aria-label="추가할 단어 검색"
        />
        <button
          type="submit"
          disabled={isSearching}
          className="border rounded px-4 py-2 hover:bg-gray-100 disabled:opacity-50"
        >
          {isSearching ? "검색 중" : "검색"}
        </button>
      </form>

      {message && <p className="text-sm text-gray-600">{message}</p>}

      {results && results.length > 0 && (
        <ul className="border rounded divide-y">
          {results.map((word) => (
            <li key={word.id} className="flex items-center gap-3 px-3 py-2">
              <div className="flex-1 min-w-0">
                <span className="font-semibold">{word.name}</span>
                <p className="text-sm text-gray-500 truncate">{word.meaning}</p>
              </div>
              <button
                type="button"
                onClick={() => add(word)}
                disabled={addingWordId !== null}
                className="border rounded px-3 py-1 text-sm hover:bg-gray-100 disabled:opacity-50"
              >
                {addingWordId === word.id ? "추가 중" : "추가"}
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
