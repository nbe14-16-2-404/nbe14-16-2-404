"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import {
  type GameAppPage,
  formatPublishedAt,
  gameAppUrl,
  getPublicGames,
} from "@/domain/gameApp/api";
import Pagination from "@/domain/vocabulary/components/Pagination";

const PAGE_SIZE = 10;

// 공개 게임 목록. 회원들이 만들어 발행한 게임을 둘러본다. 로그인 없이 볼 수 있다.
export default function Page() {
  const [page, setPage] = useState(1);
  const [games, setGames] = useState<GameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");

  useEffect(() => {
    let ignore = false;

    getPublicGames(page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      setGames(res.ok ? res.data : null);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [page]);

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

      {errorMsg && <p className="text-red-600">{errorMsg}</p>}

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
                href={gameAppUrl(game.id)}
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
                </p>
              </Link>
            </li>
          ))}
        </ul>
      )}

      {games && (
        <Pagination
          page={page}
          totalPages={games.pageable.totalPages}
          onChange={setPage}
        />
      )}
    </div>
  );
}
