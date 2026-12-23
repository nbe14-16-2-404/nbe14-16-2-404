"use client";

import Link from "next/link";
import { useParams, useSearchParams } from "next/navigation";

import { useEffect, useState } from "react";

import {
  FROM_LIST,
  type GameAppDto,
  formatPublishedAt,
  getPublicGame,
} from "@/domain/gameApp/api";
import { playUrl } from "@/domain/play/api";

// 플레이 링크 복사. 받은 사람이 링크를 열면 바로 그 게임의 플레이 화면으로 간다.
function ShareLinkButton({ gameId }: { gameId: number }) {
  // "copied": 복사함, "manual": 복사하지 못해서 링크를 직접 보여 줌
  const [state, setState] = useState<"idle" | "copied" | "manual">("idle");
  const [link, setLink] = useState("");

  const copy = async () => {
    // 지금 보고 있는 사이트 주소로 만든다. 로컬·미리보기·운영 어디서든 그곳의 링크가 된다.
    const url = window.location.origin + playUrl(gameId);
    setLink(url);

    try {
      // 클립보드는 https(또는 localhost)에서만 쓸 수 있고, 브라우저가 막을 수도 있다.
      await navigator.clipboard.writeText(url);
      setState("copied");
    } catch {
      setState("manual");
    }
  };

  return (
    <div className="flex flex-col gap-2">
      <button
        type="button"
        onClick={copy}
        className="rounded border border-gray-700 p-3 text-center hover:bg-gray-100"
      >
        링크 복사
      </button>

      <p role="status" className="text-center text-sm text-gray-500">
        {state === "copied" && "플레이 링크를 복사했어요."}
        {state === "manual" &&
          "복사하지 못했어요. 아래 링크를 직접 복사해 주세요."}
      </p>

      {state === "manual" && (
        <input
          readOnly
          value={link}
          aria-label="플레이 링크"
          onFocus={(e) => e.currentTarget.select()}
          className="rounded border border-gray-300 p-2 text-sm"
        />
      )}
    </div>
  );
}

// 주소의 게임 번호. 숫자가 아니면(예: /game-apps/abc) null
const toGameId = (raw: string | string[] | undefined) => {
  const id = Number(raw);

  return typeof raw === "string" && Number.isInteger(id) && id > 0 ? id : null;
};

const NOT_FOUND_MSG = "게임을 찾을 수 없어요.";

// 공개 게임 상세. 게임 설명을 보고 플레이 화면으로 들어간다. 로그인 없이 볼 수 있다.
export default function GameAppPage() {
  const gameId = toGameId(useParams().id);
  // 게임 목록에서 들어왔으면 목록으로, 그 밖에는(로비, 주소로 바로 들어옴) 홈으로 돌아간다.
  const isFromList = useSearchParams().get("from") === FROM_LIST;
  const [game, setGame] = useState<GameAppDto | null>(null);
  const [errorMsg, setErrorMsg] = useState("");

  useEffect(() => {
    if (gameId === null) return;

    let ignore = false;

    getPublicGame(gameId).then((res) => {
      if (ignore) return;

      setGame(res.ok ? res.data : null);
      // 없는 번호, 발행 전, 비공개는 모두 404로 온다. 서버 문구 대신 이 화면의 안내를 보여 준다.
      if (res.ok) setErrorMsg("");
      else
        setErrorMsg(
          res.resultCode?.startsWith("404") ? NOT_FOUND_MSG : res.msg,
        );
    });

    return () => {
      ignore = true;
    };
  }, [gameId]);

  // 번호가 잘못된 주소는 서버에 묻지 않고 바로 안내한다.
  const shownErrorMsg = gameId === null ? NOT_FOUND_MSG : errorMsg;

  return (
    <div className="flex flex-1 flex-col gap-4 p-4">
      <Link
        href={isFromList ? "/game-apps" : "/"}
        className="text-sm text-gray-500 underline"
      >
        {isFromList ? "← 게임 목록" : "← 홈"}
      </Link>

      {shownErrorMsg && <p className="text-red-600">{shownErrorMsg}</p>}

      {!game && !shownErrorMsg && <p className="text-gray-500">불러오는 중</p>}

      {game && (
        <>
          <div className="flex items-baseline gap-2">
            <h1 className="min-w-0 text-xl font-bold break-words">
              {game.title}
            </h1>
            <span className="shrink-0 rounded border px-1.5 text-xs text-gray-500">
              {game.dimension.toUpperCase()}
            </span>
          </div>

          <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 rounded-lg border border-gray-300 p-3 text-sm">
            <dt className="text-gray-500">만든 사람</dt>
            <dd>{game.ownerName}</dd>
            <dt className="text-gray-500">발행</dt>
            <dd>
              {formatPublishedAt(game)} (v{game.publishedVersion})
            </dd>
            <dt className="text-gray-500">한 방 최대 인원</dt>
            <dd>{game.maxPlayers}명</dd>
          </dl>

          <p className="text-sm break-words whitespace-pre-wrap">
            {game.description || "설명이 없어요."}
          </p>

          <Link
            href={playUrl(game.id)}
            className="rounded bg-gray-700 p-3 text-center text-white hover:bg-gray-800"
          >
            플레이
          </Link>

          <ShareLinkButton gameId={game.id} />
        </>
      )}
    </div>
  );
}
