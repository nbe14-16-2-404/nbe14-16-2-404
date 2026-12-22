"use client";

import { useEffect, useState } from "react";

import {
  getGamesForAdmin,
  hideGame,
  unhideGame,
} from "@/domain/studio/adminApi";
import type { GameAppDto, GameAppPage } from "@/domain/studio/api";
import Pagination from "@/domain/vocabulary/components/Pagination";
import withAdmin from "@/global/auth/hoc/withAdmin";

const PAGE_SIZE = 20;

const TABS = [
  { hidden: false, label: "공개 중" },
  { hidden: true, label: "비공개" },
];

type Query = { hidden: boolean; page: number };

// 운영자용 게임 관리. 문제 있는 게임을 목록·상세·새 입장에서 내리고, 다시 공개한다.
export default withAdmin(function Page() {
  const [query, setQuery] = useState<Query>({ hidden: false, page: 1 });
  const [games, setGames] = useState<GameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [pendingId, setPendingId] = useState<number | null>(null);

  useEffect(() => {
    let ignore = false;

    getGamesForAdmin(query.hidden, query.page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      // 마지막 쪽의 게임을 모두 옮겨 그 쪽이 없어졌으면 남아 있는 마지막 쪽을 보여 준다.
      const lastPage = res.ok ? Math.max(1, res.data.pageable.totalPages) : 1;
      if (res.ok && query.page > lastPage) {
        setQuery({ ...query, page: lastPage });
        return;
      }

      setGames(res.ok ? res.data : null);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [query]);

  const selectTab = (hidden: boolean) => {
    if (hidden === query.hidden) return;
    setGames(null); // 다른 탭의 목록에 새 탭의 버튼이 붙어 보이지 않게 비운다
    setQuery({ hidden, page: 1 });
  };

  const toggle = async (game: GameAppDto) => {
    const question = query.hidden
      ? `'${game.title}'을(를) 다시 공개할까요?`
      : `'${game.title}'을(를) 비공개로 바꿀까요?\n목록에서 빠지고 새로 들어올 수 없으며, 제작자가 다시 발행할 수도 없습니다. 이미 플레이 중인 사람은 나갈 때까지 계속할 수 있습니다.`;
    if (!confirm(question)) return;

    setPendingId(game.id);
    const res = await (query.hidden ? unhideGame(game.id) : hideGame(game.id));
    setPendingId(null);

    if (!res.ok) alert(res.msg);
    setQuery((prev) => ({ ...prev })); // 같은 쪽을 다시 불러온다
  };

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">게임 관리</h1>

      <div className="flex gap-2">
        {TABS.map((tab) => (
          <button
            key={tab.label}
            type="button"
            onClick={() => selectTab(tab.hidden)}
            aria-pressed={tab.hidden === query.hidden}
            disabled={pendingId !== null}
            className={`rounded px-3 py-1 text-sm disabled:opacity-50 ${
              tab.hidden === query.hidden
                ? "bg-gray-700 text-white"
                : "border border-gray-300 hover:bg-gray-100"
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {errorMsg && <p className="text-red-600">{errorMsg}</p>}

      {!games && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {games && games.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          {query.hidden
            ? "비공개로 바꾼 게임이 없어요."
            : "공개 중인 게임이 없어요."}
        </p>
      )}

      {games && games.content.length > 0 && (
        <ul className="divide-y rounded border">
          {games.content.map((game) => (
            <li key={game.id} className="flex items-center gap-3 p-3">
              <div className="min-w-0 flex-1">
                <p className="truncate font-bold">{game.title}</p>
                <p className="truncate text-xs text-gray-500">
                  {game.ownerName} · {game.dimension.toUpperCase()} ·{" "}
                  {game.publishedVersion > 0
                    ? `v${game.publishedVersion}`
                    : "발행한 적 없음"}
                </p>
                {game.description && (
                  <p className="line-clamp-2 text-sm">{game.description}</p>
                )}
              </div>
              <button
                type="button"
                onClick={() => toggle(game)}
                disabled={pendingId !== null}
                className={`shrink-0 rounded border px-3 py-1 text-sm disabled:opacity-50 ${
                  query.hidden
                    ? "border-gray-700 hover:bg-gray-100"
                    : "border-red-600 text-red-600 hover:bg-red-50"
                }`}
              >
                {query.hidden ? "다시 공개" : "비공개"}
              </button>
            </li>
          ))}
        </ul>
      )}

      {games && (
        <Pagination
          page={query.page}
          totalPages={games.pageable.totalPages}
          onChange={(page) => setQuery({ ...query, page })}
        />
      )}
    </div>
  );
});
