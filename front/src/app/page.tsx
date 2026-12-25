"use client";

import Link from "next/link";

import { useEffect, useState } from "react";

import { getFriends } from "@/domain/friend/api";
import type { FriendDto } from "@/domain/friend/types";
import { type GameAppDto, getPublicGames } from "@/domain/gameApp/api";
import GameCard from "@/domain/gameApp/components/GameCard";
import { useAuthContext } from "@/global/auth/hooks/useAuth";

// 로비에 보여 줄 수. 더 보려면 각각 게임 목록(/game-apps), 친구 화면(/friends)으로 간다.
const GAME_COUNT = 12;
const FRIEND_COUNT = 12;

const SECTION_TITLE_CLASS = "text-lg font-bold";

// 메인 화면(로비). 들어오자마자 플레이할 게임을 고를 수 있게 게임 카드를 보여 준다.
// 넓게 쓰는 화면이라 공통 틀(ClientLayout)의 WIDE_PATHS에 주소가 들어 있다.
export default function Page() {
  const { isLogin } = useAuthContext();

  const [games, setGames] = useState<GameAppDto[] | null>(null);
  const [gamesErrorMsg, setGamesErrorMsg] = useState("");
  // "다시 시도"를 누를 때마다 올려서 게임 목록을 다시 불러온다.
  const [retryCount, setRetryCount] = useState(0);

  const [friends, setFriends] = useState<FriendDto[]>([]);

  useEffect(() => {
    let ignore = false;

    getPublicGames(1, GAME_COUNT).then((res) => {
      if (ignore) return;

      if (res.ok) setGames(res.data.content);
      setGamesErrorMsg(res.ok ? "" : res.msg);
    });

    return () => {
      ignore = true;
    };
  }, [retryCount]);

  useEffect(() => {
    if (!isLogin) return;

    let ignore = false;

    // 친구 줄은 곁들이는 정보라, 불러오지 못하면 오류를 띄우지 않고 "친구 추가"만 보여 준다.
    getFriends(1, FRIEND_COUNT).then((res) => {
      if (ignore) return;

      setFriends(res.data?.content ?? []);
    });

    return () => {
      ignore = true;
      // 로그아웃하면 비운다. 이 화면은 떠나도 상태가 남아서, 비우지 않으면 다른 계정으로
      // 로그인했을 때 새 목록이 오기 전까지 이전 계정의 친구가 보인다.
      setFriends([]);
    };
  }, [isLogin]);

  return (
    <div className="flex flex-1 flex-col gap-8 p-6">
      {isLogin && (
        <section aria-label="친구" className="flex gap-4 overflow-x-auto">
          <FriendCircle label="친구 추가">
            <span className="text-2xl text-gray-500">+</span>
          </FriendCircle>
          {friends.map((friend) => (
            <FriendCircle
              key={friend.friendshipId}
              label={friend.nickname}
              // 친구가 방에 들어가 있으면 플레이 중인 게임 제목
              description={friend.playingGame?.gameTitle}
            >
              <img
                src={friend.profileImgUrl}
                alt=""
                className="h-full w-full object-cover"
              />
            </FriendCircle>
          ))}
        </section>
      )}

      <section className="flex flex-col gap-3">
        <div className="flex items-baseline justify-between">
          <h2 className={SECTION_TITLE_CLASS}>새로 나온 게임</h2>
          <Link href="/game-apps" className="text-sm text-gray-500 underline">
            전체 보기
          </Link>
        </div>

        {gamesErrorMsg && (
          <div className="flex items-center gap-2">
            <p className="text-red-600">{gamesErrorMsg}</p>
            <button
              type="button"
              onClick={() => setRetryCount((count) => count + 1)}
              className="shrink-0 rounded border px-2 py-1 text-sm hover:bg-gray-100"
            >
              다시 시도
            </button>
          </div>
        )}

        {!games && !gamesErrorMsg && (
          <p className="text-gray-500">불러오는 중</p>
        )}

        {games && games.length === 0 && (
          <p className="py-10 text-center text-gray-500">
            아직 공개된 게임이 없어요.
          </p>
        )}

        {games && games.length > 0 && (
          <ul className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-6">
            {games.map((game) => (
              <li key={game.id} className="min-w-0">
                <GameCard game={game} />
              </li>
            ))}
          </ul>
        )}
      </section>

      <section className="flex flex-col gap-3">
        <h2 className={SECTION_TITLE_CLASS}>주목할 게임</h2>
        <Link
          href="/games"
          className="flex items-end gap-4 overflow-hidden rounded-lg border border-[#e0a800] bg-[#ffc83d] px-6 pt-4 hover:border-gray-700"
        >
          <span className="flex flex-1 flex-col gap-1 self-center pb-4">
            <span className="text-lg font-bold">세종 봇과 끝말잇기</span>
            <span className="text-sm text-gray-800">
              기다림 없이 봇과 1:1. 표준국어대사전으로 검증하고, 마음에 드는
              단어는 단어장에 저장해요.
            </span>
          </span>
          <img
            src="/brand/sejong-bust.png"
            alt=""
            width={287}
            height={360}
            className="h-32 w-auto shrink-0"
          />
        </Link>
      </section>
    </div>
  );
}

// 친구 줄의 동그라미 하나. 누르면 친구 화면으로 간다.
function FriendCircle({
  label,
  description,
  children,
}: {
  label: string;
  description?: string;
  children: React.ReactNode;
}) {
  return (
    <Link
      href="/friends"
      className="flex w-16 shrink-0 flex-col items-center gap-1 text-center"
    >
      <span className="flex h-14 w-14 items-center justify-center overflow-hidden rounded-full border border-gray-300 bg-gray-100">
        {children}
      </span>
      <span className="w-full truncate text-xs">{label}</span>
      {description && (
        <span className="w-full truncate text-xs text-gray-500">
          {description}
        </span>
      )}
    </Link>
  );
}
