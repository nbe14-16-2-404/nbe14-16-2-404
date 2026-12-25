"use client";

import { useEffect, useState } from "react";

import {
  getGamesForAdmin,
  getUnpublishedGamesForAdmin,
  hideGame,
  unhideGame,
} from "@/domain/studio/adminApi";
import type { GameAppDto, GameAppPage } from "@/domain/studio/api";
import Pagination from "@/domain/vocabulary/components/Pagination";
import withAdmin from "@/global/auth/hoc/withAdmin";

import ReportedGames from "./ReportedGames";
import { getHideQuestion } from "./hideQuestion";

const PAGE_SIZE = 20;

const TABS = [
  { key: "public", label: "공개 중", emptyMsg: "공개 중인 게임이 없어요." },
  {
    key: "unpublished",
    label: "제작자가 내림",
    emptyMsg: "제작자가 공개를 내린 게임이 없어요.",
  },
  {
    key: "hidden",
    label: "비공개",
    emptyMsg: "비공개로 바꾼 게임이 없어요.",
  },
  // 목록의 모양이 달라 ReportedGames가 따로 불러온다
  { key: "reported", label: "신고됨", emptyMsg: "" },
] as const;

type TabKey = (typeof TABS)[number]["key"];
type Query = { tab: TabKey; page: number };

const getGames = ({ tab, page }: Query) =>
  tab === "unpublished"
    ? getUnpublishedGamesForAdmin(page, PAGE_SIZE)
    : getGamesForAdmin(tab === "hidden", page, PAGE_SIZE);

/** 비공개 게임 중 제작자가 먼저 공개를 내린 것. 비공개를 풀어도 공개되지 않는다 */
const isUnpublishedByOwner = (game: GameAppDto) => !game.publishedAt;

function getQuestion(tab: TabKey, game: GameAppDto) {
  if (tab === "hidden")
    return isUnpublishedByOwner(game)
      ? `'${game.title}'의 비공개를 풀까요?\n제작자가 공개를 내려 둔 게임이라 바로 공개되지는 않습니다. 제작자가 다시 공개하거나 발행할 수 있게 됩니다.`
      : `'${game.title}'을(를) 다시 공개할까요?`;
  return getHideQuestion(game);
}

// 운영자용 게임 관리. 문제 있는 게임을 목록·상세·새 입장에서 내리고, 다시 공개한다. 신고된 게임도 본다.
export default withAdmin(function Page() {
  const [query, setQuery] = useState<Query>({ tab: "public", page: 1 });
  const [games, setGames] = useState<GameAppPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [pendingId, setPendingId] = useState<number | null>(null);

  useEffect(() => {
    if (query.tab === "reported") return;

    let ignore = false;

    getGames(query).then((res) => {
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

  const isHiddenTab = query.tab === "hidden";
  const isReportedTab = query.tab === "reported";

  const selectTab = (tab: TabKey) => {
    if (tab === query.tab) return;
    setGames(null); // 다른 탭의 목록에 새 탭의 버튼이 붙어 보이지 않게 비운다
    setErrorMsg("");
    setQuery({ tab, page: 1 });
  };

  const toggle = async (game: GameAppDto) => {
    if (!confirm(getQuestion(query.tab, game))) return;

    setPendingId(game.id);
    const res = await (isHiddenTab ? unhideGame(game.id) : hideGame(game.id));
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
            key={tab.key}
            type="button"
            onClick={() => selectTab(tab.key)}
            aria-pressed={tab.key === query.tab}
            disabled={pendingId !== null}
            className={`rounded px-3 py-1 text-sm disabled:opacity-50 ${
              tab.key === query.tab
                ? "bg-gray-700 text-white"
                : "border border-gray-300 hover:bg-gray-100"
            }`}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {isReportedTab && <ReportedGames />}

      {errorMsg && <p className="text-red-600">{errorMsg}</p>}

      {!games && !errorMsg && !isReportedTab && (
        <p className="text-gray-500">불러오는 중</p>
      )}

      {games && games.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          {TABS.find((tab) => tab.key === query.tab)?.emptyMsg}
        </p>
      )}

      {games && games.content.length > 0 && (
        <ul className="divide-y rounded border">
          {games.content.map((game) => (
            <li key={game.id} className="flex items-center gap-3 p-3">
              <div className="min-w-0 flex-1">
                <p className="truncate font-bold">{game.title}</p>
                <p className="truncate text-xs text-gray-500">
                  {game.ownerName} · {game.dimension.toUpperCase()} · v
                  {game.publishedVersion}
                  {isHiddenTab &&
                    isUnpublishedByOwner(game) &&
                    " · 제작자가 공개를 내린 게임"}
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
                  isHiddenTab
                    ? "border-gray-700 hover:bg-gray-100"
                    : "border-red-600 text-red-600 hover:bg-red-50"
                }`}
              >
                {!isHiddenTab
                  ? "비공개"
                  : isUnpublishedByOwner(game)
                    ? "비공개 풀기"
                    : "다시 공개"}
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
