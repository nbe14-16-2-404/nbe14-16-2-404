"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import Pagination from "@/domain/vocabulary/components/Pagination";
import withLogin from "@/global/auth/hoc/withLogin";
import { useAuthContext } from "@/global/auth/hooks/useAuth";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

type PageDtoRankingDto = components["schemas"]["PageDtoRankingDto"];
// 순위(rank)는 10판 미만이면 null로 온다. 자동 생성된 타입에는 null이 빠져 있어 여기서 보탠다.
type MemberStatsDto = Omit<components["schemas"]["MemberStatsDto"], "rank"> & {
  rank: number | null;
};

const PAGE_SIZE = 20;

// 랭킹에 들려면 필요한 판수 (백엔드 기준과 같다)
const RANKING_MIN_GAMES = 10;

const ROW_CLASS = "grid grid-cols-[3rem_1fr_4rem] items-center px-2 py-2";

// 랭킹 화면(⑥의 랭킹 표)
export default withLogin(function Page() {
  const { loginMember } = useAuthContext();

  const [rankings, setRankings] = useState<PageDtoRankingDto | null>(null);
  const [myStats, setMyStats] = useState<MemberStatsDto | null>(null);
  const [page, setPage] = useState(1);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  useEffect(() => {
    // 쪽 번호를 빠르게 바꾸면 앞선 요청의 응답이 더 늦게 올 수 있다.
    // 그 응답이 지금 쪽의 목록을 덮어쓰지 않게, 쪽이 바뀐 뒤에 온 응답은 버린다.
    let ignore = false;

    client
      .GET("/api/v1/rankings", {
        params: { query: { page, pageSize: PAGE_SIZE } },
      })
      .then((res) => {
        if (ignore) return;

        if (res.error) {
          setErrorMsg(res.error.msg);
          return;
        }

        setRankings(res.data.data);
        setErrorMsg(null);
      })
      .catch(() => {
        if (!ignore) setErrorMsg("랭킹을 불러오지 못했어요.");
      });

    return () => {
      ignore = true;
    };
  }, [page]);

  // 내 순위는 목록의 현재 쪽에 없어도 따로 보여 줘야 해서 내 기록에서 가져온다.
  useEffect(() => {
    client
      .GET("/api/v1/members/me/stats")
      .then((res) => {
        if (res.error) return;

        setMyStats(res.data.data);
      })
      .catch(() => {});
  }, []);

  const isMeOnPage =
    rankings?.content.some((row) => row.memberId === loginMember.id) ?? false;

  // 내 줄이 지금 보는 쪽에 없으면 표 위나 아래에 따로 보여 준다.
  // 내 순위가 이 쪽의 첫 줄보다 앞이면 위, 아니면 아래다.
  // 순위가 같으면 회원 번호가 작은 쪽이 먼저 나온다 (백엔드 정렬 기준과 같다).
  const myRank = myStats?.rank ?? null;
  const firstRow = rankings?.content[0];
  const isMeBeforePage =
    myRank !== null &&
    firstRow !== undefined &&
    (myRank < firstRow.rank ||
      (myRank === firstRow.rank && loginMember.id < firstRow.memberId));
  const myRow = myStats && myRank !== null && !isMeOnPage && (
    <div className={`${ROW_CLASS} rounded bg-gray-200 font-bold`}>
      <span>{myRank}</span>
      <span className="truncate">{loginMember.name} (나)</span>
      <span className="text-right">{myStats.winRate}%</span>
    </div>
  );

  return (
    <div className="flex flex-1 flex-col gap-4 p-4">
      <div className="flex items-baseline justify-between">
        <h1 className="text-lg font-bold">랭킹</h1>
        <span className="text-sm text-gray-500">
          기준: 승률, {RANKING_MIN_GAMES}판 이상
        </span>
      </div>

      {errorMsg && (
        <p className="rounded border border-dashed border-gray-400 p-3 text-sm">
          ⚠ {errorMsg}
        </p>
      )}

      {/* 요청이 실패한 쪽에서는 표를 숨긴다. 쪽 번호와 맞지 않는 이전 쪽의 표가 남지 않게 한다. */}
      {rankings && !errorMsg && (
        <section className="rounded-lg border border-gray-300 p-2 text-sm">
          <div className={`${ROW_CLASS} font-bold`}>
            <span>순위</span>
            <span>닉네임</span>
            <span className="text-right">승률</span>
          </div>

          {rankings.content.length === 0 && (
            <p className="py-6 text-center text-gray-500">
              아직 {RANKING_MIN_GAMES}판을 채운 회원이 없어요.
            </p>
          )}

          {myRow && isMeBeforePage && (
            <>
              {myRow}
              <p className="px-2 text-gray-400">…</p>
            </>
          )}

          <ul className="divide-y divide-gray-200">
            {rankings.content.map((row) => {
              const isMe = row.memberId === loginMember.id;

              return (
                <li
                  key={row.memberId}
                  className={`${ROW_CLASS} ${isMe ? "rounded bg-gray-200 font-bold" : ""}`}
                >
                  <span>{row.rank}</span>
                  <span className="truncate">
                    {row.nickname}
                    {isMe && " (나)"}
                  </span>
                  <span className="text-right">{row.winRate}%</span>
                </li>
              );
            })}
          </ul>

          {myRow && !isMeBeforePage && (
            <>
              <p className="px-2 text-gray-400">…</p>
              {myRow}
            </>
          )}
        </section>
      )}

      {myStats && myStats.rank === null && (
        <p className="text-center text-sm text-gray-500">
          {RANKING_MIN_GAMES}판을 채우면 순위에 올라요. (지금{" "}
          {myStats.totalGames}판)
        </p>
      )}

      {rankings && (
        <Pagination
          page={page}
          totalPages={rankings.pageable.totalPages}
          onChange={setPage}
        />
      )}

      <Link
        href="/members/me"
        className="mt-auto pt-4 text-center text-sm text-gray-500 underline"
      >
        내 기록 보기
      </Link>
    </div>
  );
});
