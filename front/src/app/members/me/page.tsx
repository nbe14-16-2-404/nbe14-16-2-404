"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import Pagination from "@/domain/vocabulary/components/Pagination";
import withLogin from "@/global/auth/hoc/withLogin";
import { useAuthContext } from "@/global/auth/hooks/useAuth";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type MemberStatsDto = components["schemas"]["MemberStatsDto"];
type PageDtoGameDto = components["schemas"]["PageDtoGameDto"];
type GameDto = components["schemas"]["GameDto"];

const GAMES_PAGE_SIZE = 5;

const END_REASON_LABEL: Record<GameDto["endReason"], string> = {
  SURRENDER: "기권",
  NO_WORD: "단어를 잇지 못함",
  TIMEOUT: "시간 초과",
};

// "2026-12-17T10:20:30" -> "12/17"
const toMonthDay = (dateTime: string) =>
  `${dateTime.slice(5, 7)}/${dateTime.slice(8, 10)}`;

function StatCard({ value, label }: { value: string; label: string }) {
  return (
    <div className="rounded-lg border border-gray-300 p-3 text-center">
      <div className="text-xl font-bold">{value}</div>
      <div className="text-sm text-gray-500">{label}</div>
    </div>
  );
}

// 내 기록 화면(⑥의 내 기록·지난 대전). 랭킹 표는 랭킹 화면에서 보여 준다.
export default withLogin(function Page() {
  const { loginMember } = useAuthContext();

  const [stats, setStats] = useState<MemberStatsDto | null>(null);
  const [games, setGames] = useState<PageDtoGameDto | null>(null);
  const [page, setPage] = useState(1);
  // 두 요청의 실패를 따로 둔다. 하나로 두면 서로의 문구를 덮어쓰고, 한쪽이 성공해도 지울 수 없다.
  const [statsError, setStatsError] = useState<string | null>(null);
  const [gamesError, setGamesError] = useState<string | null>(null);

  useEffect(() => {
    client
      .GET("/api/v1/members/me/stats")
      .then((res) => {
        if (res.error) {
          setStatsError(res.error.msg);
          return;
        }

        setStats(res.data.data);
        setStatsError(null);
      })
      .catch(() => setStatsError("기록을 불러오지 못했어요."));
  }, []);

  useEffect(() => {
    // 쪽 번호를 빠르게 바꾸면 앞선 요청의 응답이 더 늦게 올 수 있다.
    // 그 응답이 지금 쪽의 목록을 덮어쓰지 않게, 쪽이 바뀐 뒤에 온 응답은 버린다.
    let ignore = false;

    client
      .GET("/api/v1/members/me/games", {
        params: { query: { page, pageSize: GAMES_PAGE_SIZE } },
      })
      .then((res) => {
        if (ignore) return;

        if (res.error) {
          setGamesError(res.error.msg);
          return;
        }

        setGames(res.data.data);
        setGamesError(null);
      })
      .catch(() => {
        if (!ignore) setGamesError("지난 대전을 불러오지 못했어요.");
      });

    return () => {
      ignore = true;
    };
  }, [page]);

  return (
    <div className="flex flex-1 flex-col gap-4 p-4">
      <div className="flex items-baseline justify-between">
        <h1 className="text-lg font-bold">내 기록</h1>
        <span className="text-sm text-gray-500">{loginMember.name}님</span>
      </div>

      {/* 두 요청이 같은 문구로 실패하면(예: 로그인 만료) 한 번만 보여 준다. */}
      {[...new Set([statsError, gamesError])].map(
        (errorMsg) =>
          errorMsg && (
            <p
              key={errorMsg}
              className="rounded border border-dashed border-gray-400 p-3 text-sm"
            >
              ⚠ {errorMsg}
            </p>
          ),
      )}

      {stats && (
        <>
          <div className="grid grid-cols-2 gap-2">
            <StatCard value={`${stats.totalGames}`} label="전체 판" />
            <StatCard
              value={`${stats.winCount} / ${stats.loseCount}`}
              label="승 / 패"
            />
            <StatCard value={`${stats.winRate}%`} label="승률" />
            <StatCard
              value={stats.rank === null ? "—" : `${stats.rank}위`}
              label={stats.rank === null ? "내 순위 (10판부터)" : "내 순위"}
            />
          </div>
          <p className="text-center text-sm text-gray-500">
            최고 기록: 한 판에 {stats.longestChain}턴
          </p>
        </>
      )}

      <section className="rounded-lg border border-gray-300 p-3">
        <h2 className="mb-2 font-bold">지난 대전</h2>

        {/* 요청이 실패한 쪽에서는 목록을 숨긴다. 쪽 번호와 맞지 않는 이전 쪽의 목록이 남지 않게 한다. */}
        {games && !gamesError && games.content.length === 0 && (
          <p className="py-4 text-center text-sm text-gray-500">
            아직 끝난 대전이 없어요.
          </p>
        )}

        {games && !gamesError && games.content.length > 0 && (
          <ul className="divide-y divide-gray-200 text-sm">
            {games.content.map((game) => (
              <li key={game.id} className="flex items-center gap-4 py-2">
                <span className="text-gray-500">
                  {toMonthDay(game.endedAt)}
                </span>
                <span className="font-bold">
                  {game.result === "WIN" ? "승" : "패"}
                </span>
                <span className="text-gray-500">
                  {END_REASON_LABEL[game.endReason]}
                </span>
                {/* 끝난 대전의 주소를 열면 결과 화면(④)이 그 판의 단어 목록과 저장 버튼을 보여 준다. (US-16, 와이어프레임 ⑥) */}
                {/* 줄마다 글자가 같아서, 화면 낭독기가 어느 판인지 읽을 수 있게 날짜와 승패를 aria-label에 넣는다. */}
                <Link
                  href={`/games/${game.id}`}
                  aria-label={`${toMonthDay(game.endedAt)} ${game.result === "WIN" ? "승" : "패"} 대전 단어 보기`}
                  className="ml-auto rounded border border-gray-300 px-2 py-1 text-xs hover:bg-gray-100"
                >
                  단어 보기
                </Link>
              </li>
            ))}
          </ul>
        )}

        {games && (
          <div className="mt-2">
            <Pagination
              page={page}
              totalPages={games.pageable.totalPages}
              onChange={setPage}
            />
          </div>
        )}
      </section>
    </div>
  );
});
