"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";

import { useEffect, useState } from "react";

import {
  GAME_KW_MAX_LENGTH,
  type PublicGameAppPage,
  formatPublishedAt,
  gameAppUrlFromList,
  gameListUrl,
  getPublicGames,
  readGameListParams,
} from "@/domain/gameApp/api";
import Pagination from "@/domain/vocabulary/components/Pagination";

const PAGE_SIZE = 10;

// 공개 게임 목록. 회원들이 만들어 발행한 게임을 둘러보고 이름으로 찾는다. 로그인 없이 볼 수 있다.
export default function GameListPage() {
  const { kw, page } = readGameListParams(useSearchParams());

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">게임 둘러보기</h1>
      <SearchForm kw={kw} />
      {/* 검색어가 바뀌면 앞의 결과를 지우고 새로 불러온다. 쪽만 바뀌면 받을 때까지 앞의 쪽을 보여 준다. */}
      <GameList key={kw} kw={kw} page={page} />
    </div>
  );
}

function SearchForm({ kw }: { kw: string }) {
  const router = useRouter();
  const [input, setInput] = useState(kw);
  // 뒤로 가기나 "전체 보기"로 검색어가 바뀌면 칸의 글자도 맞춘다.
  const [shownKw, setShownKw] = useState(kw);
  if (kw !== shownKw) {
    setShownKw(kw);
    setInput(kw);
  }

  const search = (e: React.FormEvent) => {
    e.preventDefault();
    if (input.trim() !== kw) router.push(gameListUrl(input.trim()));
  };

  return (
    <form onSubmit={search} role="search" className="flex gap-2">
      <input
        type="search"
        value={input}
        onChange={(e) => setInput(e.target.value)}
        placeholder="게임 이름으로 찾기"
        aria-label="게임 이름 검색"
        maxLength={GAME_KW_MAX_LENGTH}
        className="min-w-0 flex-grow rounded border px-3 py-1.5"
      />
      <button
        type="submit"
        className="shrink-0 rounded border px-3 py-1.5 text-sm hover:bg-gray-100"
      >
        검색
      </button>
    </form>
  );
}

function GameList({ kw, page }: { kw: string; page: number }) {
  const router = useRouter();
  const [games, setGames] = useState<PublicGameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // "다시 시도"를 누를 때마다 올려서 같은 쪽을 다시 불러온다.
  const [retryCount, setRetryCount] = useState(0);

  useEffect(() => {
    let ignore = false;

    getPublicGames(page, PAGE_SIZE, kw).then((res) => {
      if (ignore) return;

      // 실패해도 앞서 받은 목록과 쪽 번호는 그대로 둔다. 지우면 다른 쪽으로 돌아갈 방법이 없어진다.
      if (res.ok) setGames(res.data);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [page, kw, retryCount]);

  return (
    <>
      <div className="flex items-baseline justify-between gap-2 text-sm text-gray-500">
        <span className="min-w-0 break-words">
          {kw && <>&apos;{kw}&apos; 검색 결과 </>}
          {games && `${games.pageable.totalElements}개`}
        </span>
        {kw && (
          <Link href={gameListUrl()} className="shrink-0 underline">
            전체 보기
          </Link>
        )}
      </div>

      {errorMsg && (
        <div className="flex items-center gap-2">
          <p className="text-red-600">{errorMsg}</p>
          <button
            type="button"
            onClick={() => setRetryCount((count) => count + 1)}
            className="shrink-0 rounded border px-2 py-1 text-sm hover:bg-gray-100"
          >
            다시 시도
          </button>
        </div>
      )}

      {!games && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {games && games.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          {games.pageable.totalElements > 0 ? (
            // 게임이 줄었거나 주소의 쪽 번호가 너무 크다
            <Link href={gameListUrl(kw)} className="underline">
              이 쪽에는 게임이 없어요. 첫 쪽 보기
            </Link>
          ) : kw ? (
            "이름이 맞는 게임이 없어요."
          ) : (
            "아직 공개된 게임이 없어요."
          )}
        </p>
      )}

      {games && games.content.length > 0 && (
        <ul className="divide-y rounded border">
          {games.content.map((game) => (
            <li key={game.id}>
              <Link
                href={gameAppUrlFromList(game.id, kw, page)}
                className="flex flex-col gap-1 p-3 hover:bg-gray-100"
              >
                <div className="flex items-baseline gap-2">
                  <span className="min-w-0 truncate font-bold">
                    {game.title}
                  </span>
                  <span className="shrink-0 rounded border px-1.5 text-xs text-gray-500">
                    {game.dimension.toUpperCase()}
                  </span>
                </div>
                {game.description && (
                  <p className="truncate text-sm text-gray-500">
                    {game.description}
                  </p>
                )}
                <p className="text-xs text-gray-500">
                  {game.ownerName} · {formatPublishedAt(game)}
                  {game.playingCount > 0 && (
                    <span className="font-bold text-green-700">
                      {" "}
                      · {game.playingCount}명 플레이 중
                    </span>
                  )}
                </p>
              </Link>
            </li>
          ))}
        </ul>
      )}

      {games && (
        <Pagination
          // 강조는 실제로 받은 쪽에 맞춘다. 불러오기에 실패하면 목록이 이전 쪽 그대로라서다.
          page={games.pageable.pageNumber}
          totalPages={games.pageable.totalPages}
          onChange={(nextPage) => {
            // 실패한 쪽을 다시 누르면 주소가 같아 아무 일도 일어나지 않으므로 직접 다시 불러온다.
            if (nextPage === page) setRetryCount((count) => count + 1);
            else router.push(gameListUrl(kw, nextPage));
          }}
        />
      )}
    </>
  );
}
