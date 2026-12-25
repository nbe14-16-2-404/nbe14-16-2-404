"use client";

import Link from "next/link";
import { useParams, useRouter, useSearchParams } from "next/navigation";

import { useEffect, useState } from "react";

import {
  FROM_LIST,
  type PublicGameAppDto,
  formatPublishedAt,
  gameAppUrl,
  gameListUrl,
  getPublicGame,
  readGameListParams,
} from "@/domain/gameApp/api";
import {
  type PrivateRoomDto,
  ROOM_CODE_LENGTH,
  createPrivateRoom,
  normalizeRoomCode,
  playPrivateRoomUrl,
  playUrl,
} from "@/domain/play/api";
import ReportButton from "@/domain/report/components/ReportButton";
import { loginUrl } from "@/global/auth/nextPath";

// 플레이 링크 복사. 받은 사람이 링크를 열면 바로 그 게임의 플레이 화면으로 간다.
// path를 넘기면 그 화면의 링크를 복사한다(예: 비공개 방 링크).
function ShareLinkButton({
  gameId,
  path = playUrl(gameId),
  copiedText = "플레이 링크를 복사했어요.",
}: {
  gameId: number;
  path?: string;
  copiedText?: string;
}) {
  // "copied": 복사함, "manual": 복사하지 못해서 링크를 직접 보여 줌
  const [state, setState] = useState<"idle" | "copied" | "manual">("idle");
  const [link, setLink] = useState("");

  const copy = async () => {
    // 지금 보고 있는 사이트 주소로 만든다. 로컬·미리보기·운영 어디서든 그곳의 링크가 된다.
    const url = window.location.origin + path;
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
        {state === "copied" && copiedText}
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

// 수업용 비공개 방. 선생님이 방을 만들어 코드를 나눠 주고, 학생은 코드를 넣어 그 방에 들어간다.
function PrivateRoomPanel({
  gameId,
  maxPlayers,
}: {
  gameId: number;
  maxPlayers: number;
}) {
  const router = useRouter();
  const [room, setRoom] = useState<PrivateRoomDto | null>(null);
  const [isCreating, setIsCreating] = useState(false);
  const [createError, setCreateError] = useState("");
  const [needsLogin, setNeedsLogin] = useState(false);
  const [code, setCode] = useState("");
  const [codeError, setCodeError] = useState("");

  const create = async () => {
    setIsCreating(true);
    const res = await createPrivateRoom(gameId);
    setIsCreating(false);

    if (res.ok) {
      setRoom(res.data);
      setCreateError("");
      setNeedsLogin(false);
      return;
    }
    const isLoginError = res.resultCode?.startsWith("401") ?? false;
    setNeedsLogin(isLoginError);
    setCreateError(
      isLoginError ? "로그인하면 비공개 방을 만들 수 있어요." : res.msg,
    );
  };

  const enter = (e: React.FormEvent) => {
    e.preventDefault();
    const normalized = normalizeRoomCode(code);
    if (normalized.length !== ROOM_CODE_LENGTH) {
      setCodeError(`방 코드 ${ROOM_CODE_LENGTH}자리를 입력해 주세요.`);
      return;
    }
    // 코드가 맞는지는 플레이 화면에서 입장권을 받을 때 서버가 확인한다.
    router.push(playPrivateRoomUrl(gameId, normalized));
  };

  return (
    <section className="flex flex-col gap-3 rounded-lg border border-gray-300 p-3">
      <h2 className="font-bold">수업용 비공개 방</h2>
      <p className="text-sm text-gray-500">
        방을 만들고 코드를 나눠 주면, 코드를 아는 사람만 같은 방에 들어와요. 한
        방에는 만든 사람을 포함해 {maxPlayers}명까지 들어올 수 있고, 아무도 없는
        채로 10분이 지나면 방이 닫혀요.
      </p>

      {room ? (
        <div className="flex flex-col gap-2">
          <p className="text-center text-sm text-gray-500">방 코드</p>
          <p className="text-center font-mono text-3xl font-bold tracking-widest">
            {room.roomCode}
          </p>
          <Link
            href={playPrivateRoomUrl(gameId, room.roomCode)}
            className="rounded bg-violet-700 p-3 text-center text-white hover:bg-violet-800"
          >
            이 방에 들어가기
          </Link>
          {/* 코드가 바뀌면 새로 그려서, 옛 링크나 "복사했어요" 문구가 남지 않게 한다 */}
          <ShareLinkButton
            key={room.roomCode}
            gameId={gameId}
            path={playPrivateRoomUrl(gameId, room.roomCode)}
            copiedText="비공개 방 링크를 복사했어요."
          />
          {/* 화면을 띄워 둔 사이 방이 닫혔을 수 있다. 열려 있으면 서버가 같은 코드를, 닫혔으면 새 코드를 준다 */}
          <button
            type="button"
            onClick={create}
            disabled={isCreating}
            className="text-sm text-gray-500 underline disabled:opacity-50"
          >
            {isCreating ? "확인하는 중" : "코드 다시 받기"}
          </button>
        </div>
      ) : (
        <button
          type="button"
          onClick={create}
          disabled={isCreating}
          className="rounded border border-violet-700 p-3 text-center text-violet-800 hover:bg-violet-50 disabled:opacity-50"
        >
          {isCreating ? "만드는 중" : "비공개 방 만들기"}
        </button>
      )}

      {createError && (
        <p className="text-sm text-red-600">
          {createError}{" "}
          {needsLogin && (
            <Link href={loginUrl(gameAppUrl(gameId))} className="underline">
              로그인
            </Link>
          )}
        </p>
      )}

      <form onSubmit={enter} className="flex gap-2">
        <input
          value={code}
          onChange={(e) => {
            setCode(e.target.value);
            setCodeError("");
          }}
          placeholder="방 코드 6자리"
          aria-label="방 코드"
          maxLength={ROOM_CODE_LENGTH + 4}
          autoComplete="off"
          className="min-w-0 flex-1 rounded border border-gray-300 p-2 font-mono uppercase"
        />
        <button
          type="submit"
          className="shrink-0 rounded bg-gray-700 px-4 text-white hover:bg-gray-800"
        >
          방 코드로 입장
        </button>
      </form>
      {codeError && <p className="text-sm text-red-600">{codeError}</p>}
    </section>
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
  const searchParams = useSearchParams();
  const isFromList = searchParams.get("from") === FROM_LIST;
  const list = readGameListParams(searchParams);
  const [game, setGame] = useState<PublicGameAppDto | null>(null);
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
        href={isFromList ? gameListUrl(list.kw, list.page) : "/"}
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
            {game.playingCount > 0 && (
              <>
                <dt className="text-gray-500">플레이 중</dt>
                <dd className="font-bold text-green-700">
                  {game.playingCount}명
                </dd>
              </>
            )}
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

          <PrivateRoomPanel gameId={game.id} maxPlayers={game.maxPlayers} />

          <ReportButton game={game} />
        </>
      )}
    </div>
  );
}
