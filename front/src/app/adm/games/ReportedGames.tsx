import { useEffect, useState } from "react";

import {
  type GameReportPage,
  REPORT_REASONS,
  type ReportedGameDto,
  type ReportedGamePage,
  getGameReports,
  getReportedGames,
  resolveGameReports,
} from "@/domain/report/api";
import { hideGame } from "@/domain/studio/adminApi";
import type { GameAppDto } from "@/domain/studio/api";
import Pagination from "@/domain/vocabulary/components/Pagination";

import { getHideQuestion } from "./hideQuestion";

const PAGE_SIZE = 20;

const formatTime = (time: string) => new Date(time).toLocaleString("ko-KR");

// 신고됨 탭. 처리되지 않은 신고가 있는 게임을 보고, 신고를 읽은 뒤 처리됨으로 넘기거나 게임을 비공개로 바꾼다.
export default function ReportedGames() {
  const [query, setQuery] = useState({ page: 1 });
  const [games, setGames] = useState<ReportedGamePage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [openId, setOpenId] = useState<number | null>(null);

  useEffect(() => {
    let ignore = false;

    getReportedGames(query.page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      // 마지막 쪽의 게임을 모두 처리해 그 쪽이 없어졌으면 남아 있는 마지막 쪽을 보여 준다.
      const lastPage = res.ok ? Math.max(1, res.data.pageable.totalPages) : 1;
      if (res.ok && query.page > lastPage) {
        setQuery({ page: lastPage });
        return;
      }

      setGames(res.ok ? res.data : null);
      setErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [query]);

  const reload = (doneId: number) => {
    setOpenId((prev) => (prev === doneId ? null : prev)); // 그사이 다른 게임을 열었으면 그대로 둔다
    setQuery((prev) => ({ ...prev })); // 같은 쪽을 다시 불러온다
  };

  if (errorMsg) return <p className="text-red-600">{errorMsg}</p>;
  if (!games) return <p className="text-gray-500">불러오는 중</p>;
  if (games.content.length === 0)
    return (
      <p className="py-10 text-center text-gray-500">신고된 게임이 없어요.</p>
    );

  return (
    <>
      <ul className="divide-y rounded border">
        {games.content.map((item) => (
          <li key={item.game.id} className="flex flex-col gap-3 p-3">
            <ReportedGameRow
              item={item}
              isOpen={item.game.id === openId}
              onToggle={() =>
                setOpenId(item.game.id === openId ? null : item.game.id)
              }
            />
            {item.game.id === openId && (
              <GameReports
                game={item.game}
                onDone={() => reload(item.game.id)}
              />
            )}
          </li>
        ))}
      </ul>

      <Pagination
        page={query.page}
        totalPages={games.pageable.totalPages}
        onChange={(page) => {
          setOpenId(null);
          setQuery({ page });
        }}
      />
    </>
  );
}

function ReportedGameRow({
  item: { game, reportCount, lastReportedAt },
  isOpen,
  onToggle,
}: {
  item: ReportedGameDto;
  isOpen: boolean;
  onToggle: () => void;
}) {
  return (
    <div className="flex items-center gap-3">
      <div className="min-w-0 flex-1">
        <p className="truncate font-bold">{game.title}</p>
        <p className="truncate text-xs text-gray-500">
          {game.ownerName} ·{" "}
          {game.publishedAt ? "공개 중" : "제작자가 공개를 내린 게임"}
        </p>
        <p className="text-sm">
          신고 {reportCount}건 · 마지막 {formatTime(lastReportedAt)}
        </p>
      </div>
      <button
        type="button"
        onClick={onToggle}
        aria-expanded={isOpen}
        className="shrink-0 rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100"
      >
        {isOpen ? "접기" : "신고 보기"}
      </button>
    </div>
  );
}

function GameReports({
  game,
  onDone,
}: {
  game: GameAppDto;
  onDone: () => void;
}) {
  const [page, setPage] = useState(1);
  const [reports, setReports] = useState<GameReportPage | null>(null);
  // 화면에서 본 신고 중 가장 나중 것의 시각. 그 뒤에 들어온 신고는 처리됨으로 넘기지 않는다.
  // 최근 순이라 1쪽을 받을 때만 바꾼다. 뒤쪽을 보는 사이 들어온 신고는 아직 보지 못한 것이다.
  const [seenUntil, setSeenUntil] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [isPending, setIsPending] = useState(false);

  useEffect(() => {
    let ignore = false;

    getGameReports(game.id, page, PAGE_SIZE).then((res) => {
      if (ignore) return;

      setErrorMsg(res.ok ? "" : res.msg);
      if (!res.ok) return;

      // 다른 운영자가 처리해 보던 쪽이 없어졌으면 남아 있는 마지막 쪽을 보여 준다.
      const lastPage = Math.max(1, res.data.pageable.totalPages);
      if (page > lastPage) {
        setPage(lastPage);
        return;
      }

      setReports(res.data);
      if (page === 1) setSeenUntil(res.data.content[0]?.reportedAt ?? null);
    });

    return () => {
      ignore = true;
    };
  }, [game.id, page]);

  const resolve = async () => {
    if (!seenUntil || !reports) return;
    if (
      !confirm(
        `신고 ${reports.pageable.totalElements}건을 모두 처리됨으로 넘길까요?\n'${game.title}'은(는) 그대로 둡니다.`,
      )
    )
      return;

    setIsPending(true);
    const res = await resolveGameReports(game.id, seenUntil);
    setIsPending(false);

    if (!res.ok) alert(res.msg);
    else if (res.data.remainingCount > 0)
      alert(
        `보는 사이 새로 들어온 신고 ${res.data.remainingCount}건은 남겨 뒀어요.`,
      );
    onDone();
  };

  const hide = async () => {
    if (!confirm(`${getHideQuestion(game)}\n신고도 모두 처리됨으로 바뀝니다.`))
      return;

    setIsPending(true);
    const res = await hideGame(game.id);
    setIsPending(false);

    if (!res.ok) alert(res.msg);
    onDone();
  };

  return (
    <div className="flex flex-col gap-3 rounded bg-gray-50 p-3 text-sm">
      {errorMsg && <p className="text-red-600">{errorMsg}</p>}
      {!reports && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {reports && (
        <>
          {reports.content.length === 0 && (
            <p className="text-gray-500">남은 신고가 없어요.</p>
          )}
          <ul className="flex flex-col gap-3">
            {reports.content.map((report) => (
              <li key={report.id}>
                <p className="font-bold">{REPORT_REASONS[report.reason]}</p>
                {report.detail && (
                  <p className="break-words whitespace-pre-wrap">
                    {report.detail}
                  </p>
                )}
                <p className="text-xs text-gray-500">
                  {report.reporterName} · {formatTime(report.reportedAt)}
                </p>
              </li>
            ))}
          </ul>

          <Pagination
            page={page}
            totalPages={reports.pageable.totalPages}
            onChange={setPage}
          />

          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={resolve}
              disabled={isPending || !seenUntil}
              className="rounded border border-gray-700 px-3 py-1 hover:bg-gray-100 disabled:opacity-50"
            >
              처리됨
            </button>
            <button
              type="button"
              onClick={hide}
              disabled={isPending}
              className="rounded border border-red-600 px-3 py-1 text-red-600 hover:bg-red-50 disabled:opacity-50"
            >
              비공개
            </button>
          </div>
        </>
      )}
    </div>
  );
}
