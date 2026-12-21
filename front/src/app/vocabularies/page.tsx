"use client";

import { useEffect, useState } from "react";

import {
  deleteVocabulary,
  getVocabularies,
  modifyVocabulary,
} from "@/domain/vocabulary/api";
import AddWordForm from "@/domain/vocabulary/components/AddWordForm";
import Pagination from "@/domain/vocabulary/components/Pagination";
import VocabularyItem from "@/domain/vocabulary/components/VocabularyItem";
import type {
  ApiResult,
  PageDto,
  VocabularyDto,
} from "@/domain/vocabulary/types";
import withLogin from "@/global/auth/hoc/withLogin";

const PAGE_SIZE = 10;

type Filter = "all" | "notMemorized" | "memorized";

const FILTERS: { value: Filter; label: string }[] = [
  { value: "all", label: "전체" },
  { value: "notMemorized", label: "안 외움" },
  { value: "memorized", label: "외움" },
];

const toIsMemorized = (filter: Filter) =>
  filter === "all" ? undefined : filter === "memorized";

export default withLogin(function Page() {
  const [filter, setFilter] = useState<Filter>("all");
  const [page, setPage] = useState(1);
  const [reloadKey, setReloadKey] = useState(0);
  const [pageDto, setPageDto] = useState<PageDto<VocabularyDto> | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // 요청 중인 항목 ID들. 여러 항목을 연달아 눌러도 각자 잠금이 유지되도록 Set으로 둔다.
  const [busyIds, setBusyIds] = useState<ReadonlySet<number>>(new Set());

  useEffect(() => {
    let ignore = false;

    const load = async () => {
      const res = await getVocabularies({
        page,
        pageSize: PAGE_SIZE,
        isMemorized: toIsMemorized(filter),
      });
      if (ignore) return;

      if (res.error) {
        // 이전 목록이 오류 문구와 함께 남지 않도록 비운다.
        setPageDto(null);
        setErrorMsg(res.error.msg);
        return;
      }

      // 마지막 쪽의 단어가 모두 빠지면(삭제, 외움 탭에서 토글, 다른 탭에서 삭제 등) 빈 쪽이 온다.
      // 응답을 받은 뒤에 판단해야 연달아 처리한 경우도 놓치지 않는다.
      const lastPage = Math.max(1, res.data.pageable.totalPages);
      if (res.data.content.length === 0 && page > lastPage) {
        setPage(lastPage);
        return;
      }

      setErrorMsg("");
      setPageDto(res.data);
    };

    load();

    return () => {
      ignore = true;
    };
  }, [filter, page, reloadKey]);

  const reload = () => setReloadKey((k) => k + 1);

  const changeFilter = (next: Filter) => {
    setFilter(next);
    setPage(1);
  };

  // 직접 추가한 단어는 "안 외움"이고 최근 저장 순 맨 앞에 온다.
  // "외움" 탭이나 2쪽 이상을 보고 있으면 새 단어가 안 보이므로 "전체" 1쪽으로 옮긴 뒤 다시 불러온다.
  const showAdded = () => {
    changeFilter("all");
    reload();
  };

  // 항목 하나에 요청을 보내는 동안 그 항목만 잠근다. 실패하면 알리고 false를 돌려준다.
  const runOnItem = async (
    id: number,
    request: () => Promise<ApiResult<unknown>>,
  ) => {
    setBusyIds((prev) => new Set(prev).add(id));
    const res = await request();
    setBusyIds((prev) => {
      const next = new Set(prev);
      next.delete(id);
      return next;
    });

    if (res.error) {
      alert(res.error.msg);
      return false;
    }

    return true;
  };

  const toggleMemorized = async (vocabulary: VocabularyDto) => {
    const ok = await runOnItem(vocabulary.id, () =>
      modifyVocabulary(vocabulary.id, !vocabulary.isMemorized),
    );
    if (!ok) return;

    // 외움/안 외움 탭에서는 토글한 항목이 목록에서 빠진다. 빈 쪽 처리는 load()가 한다.
    reload();
  };

  const remove = async (vocabulary: VocabularyDto) => {
    if (!confirm(`'${vocabulary.word.name}'을(를) 단어장에서 삭제할까요?`))
      return;

    const ok = await runOnItem(vocabulary.id, () =>
      deleteVocabulary(vocabulary.id),
    );
    if (!ok) return;

    reload();
  };

  return (
    <div className="w-full max-w-xl mx-auto p-4 flex flex-col gap-4">
      <div className="flex items-baseline justify-between">
        <h1 className="text-xl font-bold">내 단어장</h1>
        {pageDto && (
          <span className="text-sm text-gray-500">
            {pageDto.pageable.totalElements}개
          </span>
        )}
      </div>

      <AddWordForm onAdded={showAdded} />

      <div className="flex gap-2" role="tablist">
        {FILTERS.map((f) => (
          <button
            key={f.value}
            type="button"
            role="tab"
            aria-selected={filter === f.value}
            onClick={() => changeFilter(f.value)}
            className={`px-3 py-1 rounded-full border text-sm ${
              filter === f.value
                ? "bg-gray-800 text-white border-gray-800"
                : "hover:bg-gray-100"
            }`}
          >
            {f.label}
          </button>
        ))}
      </div>

      {errorMsg && <p className="text-red-600">{errorMsg}</p>}

      {!pageDto && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {pageDto && pageDto.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          {filter === "all"
            ? "아직 저장한 단어가 없어요. 대전에서 만난 단어를 저장해 보세요."
            : "해당하는 단어가 없어요."}
        </p>
      )}

      {pageDto && pageDto.content.length > 0 && (
        <ul className="border rounded divide-y">
          {pageDto.content.map((vocabulary) => (
            <VocabularyItem
              key={vocabulary.id}
              vocabulary={vocabulary}
              disabled={busyIds.has(vocabulary.id)}
              onToggleMemorized={toggleMemorized}
              onDelete={remove}
            />
          ))}
        </ul>
      )}

      {pageDto && (
        <Pagination
          page={page}
          totalPages={pageDto.pageable.totalPages}
          onChange={setPage}
        />
      )}

      {/* 단어 뜻은 표준국어대사전에서 가져오므로 출처를 밝힌다. (와이어프레임 ⑤) */}
      <p className="pt-2 text-center text-xs text-gray-400">
        출처:{" "}
        <a
          href="https://stdict.korean.go.kr"
          target="_blank"
          rel="noopener noreferrer"
          className="underline"
        >
          국립국어원 표준국어대사전
        </a>
      </p>
    </div>
  );
});
