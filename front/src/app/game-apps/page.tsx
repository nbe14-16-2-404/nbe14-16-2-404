"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import {
  type PublicGameAppPage,
  formatPublishedAt,
  gameAppUrlFromList,
  getPublicGames,
} from "@/domain/gameApp/api";
import Pagination from "@/domain/vocabulary/components/Pagination";

const PAGE_SIZE = 10;

// 공개 게임 목록. 회원들이 만들어 발행한 게임을 둘러본다. 로그인 없이 볼 수 있다.
export default function Page() {
  const [page, setPage] = useState(1);
  const [games, setGames] = useState<PublicGameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // "다시 시도"를 누를 때마다 올려서 같은 쪽을 다시 불러온다.
  const [retryCount, setRetryCount] = useState(0);

  useEffect(() => {
    let ignore = false;

    getPublicGames(page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      // 실패해도 앞서 받은 목록과 쪽 번호는 그대로 둔다. 지우면 다른 쪽으로 돌아갈 방법이 없어진다.
      if (res.ok) setGames(res.data);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [page, retryCount]);

  return (
    <div className="flex flex-col gap-4 p-4">
      <div className="flex items-baseline justify-between">
        <h1 className="text-xl font-bold">게임 둘러보기</h1>
        {games && (
          <span className="text-sm text-gray-500">
            {games.pageable.totalElements}개
          </span>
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
          아직 공개된 게임이 없어요.
        </p>
      )}

      {games && games.content.length > 0 && (
        <ul className="divide-y rounded border">
          {games.content.map((game) => (
            <li key={game.id}>
              <Link
                href={gameAppUrlFromList(game.id)}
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
          // 실패한 쪽을 다시 눌러도 불러오게 한다. page만 바꾸면 같은 값이라 아무 일도 일어나지 않는다.
          onChange={(nextPage) => {
            setPage(nextPage);
            setRetryCount((count) => count + 1);
          }}
        />
      )}
    </div>
  );
}
