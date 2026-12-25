"use client";

import Link from "next/link";
import { useParams, useSearchParams } from "next/navigation";

import { useEffect, useReducer, useRef, useState } from "react";

import { gameAppUrl, gameListUrl, getPublicGame } from "@/domain/gameApp/api";
import {
  issuePlayTicket,
  normalizeRoomCode,
  playSocketUrl,
} from "@/domain/play/api";
import {
  ChatInput,
  KeyLabels,
  Leaderboard,
  ScriptConsole,
  Toast,
} from "@/domain/play/components/PlayHud";
import { PurchaseDialog } from "@/domain/play/components/PurchaseDialog";
import { QuestionPanel } from "@/domain/play/components/QuestionPanel";
import { hudReducer, initialHud } from "@/domain/play/hudState";
import type { PlaySession } from "@/domain/play/playSession";
import { Reconnector, isTemporary, withTimeout } from "@/domain/play/reconnect";
import { editorUrl } from "@/domain/studio/api";
import { loginUrl } from "@/global/auth/nextPath";

const HUD_BUTTON =
  "rounded border border-gray-300 bg-white px-3 py-1 text-sm hover:bg-gray-100";

// 발행 전, 제작자가 내림, 운영자가 비공개로 바꿈, 없는 번호가 모두 404로 와서 가릴 수 없다.
const GONE_MSG = "공개가 중단됐거나 없는 게임이에요.";

// 회원이 만든 게임을 하는 화면. /play/3은 발행본, /play/3?draft=1은 만드는 중인 초안(테스트 플레이)이다.
// /play/3?room={방 ID}는 같이 하기로, 친구가 있는 그 방에 들어간다.
// /play/3?code={방 코드}는 수업용 비공개 방에 들어간다.
// 3D 장면과 웹소켓은 playSession이 맡고, 여기서는 연결 순서와 그 위의 글자(HUD)만 다룬다.
export default function PlayPage() {
  const params = useParams<{ gameId: string }>();
  const gameId = Number(params.gameId);
  const searchParams = useSearchParams();
  const draft = searchParams.get("draft") === "1";
  // 같이 하기: 친구가 있는 방 (친구 화면에서 넘어옴)
  const roomId = searchParams.get("room");
  // 수업용 비공개 방: 선생님이 나눠 준 방 코드 (게임 상세에서 입력하거나 링크로 들어옴)
  const roomCode = searchParams.get("code");
  // 로그인한 뒤 이 화면으로 돌아오게 지금 주소를 넘긴다. 공유받은 링크로 들어온 사람이 로그인하고 바로 플레이하게 한다.
  const query = searchParams.toString();
  const loginHref = loginUrl(
    `/play/${params.gameId}${query ? `?${query}` : ""}`,
  );

  const containerRef = useRef<HTMLDivElement>(null);
  const sessionRef = useRef<PlaySession | null>(null);
  const [hud, dispatch] = useReducer(hudReducer, initialHud);
  const [isChatOpen, setIsChatOpen] = useState(false);
  // "다시 연결"을 누르면 늘어나서 아래 effect가 처음부터 다시 돈다.
  const [attempt, setAttempt] = useState(0);

  // 화면을 떠나면 cleanup이 연결과 장면을 지운다. 개발 모드나 뒤로 가기로 effect가 다시 돌아도 하나만 남는다.
  useEffect(() => {
    let ignore = false;
    let retryTimer: number | undefined;
    const reconnector = new Reconnector();

    const run = (isRetry: boolean) =>
      connect(isRetry).catch(() => {
        if (!ignore) retryOrFail("게임 화면을 불러오지 못했어요.");
      });

    // 플레이하다가 끊겼으면(서버 배포 등) 잠시 뒤 다시 연결하고, 여러 번 해도 안 되면 이유를 보여 준다.
    const retryOrFail = (reason: string) => {
      const delay = reconnector.nextDelay(Date.now());
      if (delay === null)
        return dispatch({
          t: "fail",
          reason: reconnector.hasJoined
            ? "연결이 끊겼어요. 잠시 뒤에 다시 연결해 주세요."
            : reason,
        });

      dispatch({ t: "reconnect" });
      setIsChatOpen(false);
      // 서버가 켜지자마자 모두가 한꺼번에 들어오지 않게 조금씩 어긋나게 한다.
      retryTimer = window.setTimeout(
        () => run(true),
        delay + Math.random() * 1000,
      );
    };

    const connect = async (isRetry: boolean) => {
      const { startPlaySession } = await import("@/domain/play/playSession");
      if (ignore) return;
      // 다시 연결하는 중이면 "다시 연결하고 있어요"를 그대로 둔다.
      if (!isRetry) {
        dispatch({ t: "start" });
        setIsChatOpen(false);
      }

      // 주소의 게임 번호가 잘못됨(예: /play/abc)
      if (!Number.isInteger(gameId))
        return dispatch({ t: "fail", reason: GONE_MSG, isGone: true });

      // 초안은 공개 상세에 없으므로 건너뛴다. 주인인지는 입장권을 줄 때 서버가 확인한다.
      if (!draft) {
        const gameRequest = getPublicGame(gameId);
        const game = await (isRetry ? withTimeout(gameRequest) : gameRequest);
        if (ignore) return;
        if (!game.ok)
          return isTemporary(game.resultCode)
            ? retryOrFail(game.msg)
            : dispatch({
                t: "fail",
                ...(game.resultCode?.startsWith("404")
                  ? { reason: GONE_MSG, isGone: true }
                  : { reason: game.msg }),
              });
        const { title, official } = game.data;
        dispatch({ t: "game", title, official });
      }

      const ticketRequest = issuePlayTicket(
        gameId,
        draft,
        roomId,
        roomCode && normalizeRoomCode(roomCode),
      );
      const issued = await (isRetry
        ? withTimeout(ticketRequest)
        : ticketRequest);
      if (ignore || !containerRef.current) return;
      if (!issued.ok) {
        if (isTemporary(issued.resultCode)) return retryOrFail(issued.msg);
        const needsLogin = issued.resultCode?.startsWith("401") ?? false;
        return dispatch({
          t: "fail",
          reason: needsLogin ? "로그인하면 플레이할 수 있어요." : issued.msg,
          needsLogin,
        });
      }

      sessionRef.current = startPlaySession(
        containerRef.current,
        playSocketUrl(issued.data.ticket),
        {
          onMessage: (message) => {
            if (message.t === "init") reconnector.joined(Date.now());
            dispatch(message);
          },
          onClose: (serverReason, canRetry) => {
            const reason = serverReason || "연결이 끊겼어요.";
            if (canRetry) retryOrFail(reason);
            else dispatch({ t: "fail", reason });
          },
          onOpenChat: () => setIsChatOpen(true),
        },
      );
    };

    run(false);

    return () => {
      ignore = true;
      window.clearTimeout(retryTimer);
      sessionRef.current?.stop();
      sessionRef.current = null;
    };
  }, [gameId, draft, roomId, roomCode, attempt]);

  const answer = (questionId: number, choice: number) => {
    dispatch({ t: "closeQuestion", id: questionId });
    sessionRef.current?.sendAnswer(questionId, choice);
  };

  const closePurchase = () => {
    dispatch({ t: "closePurchase" });
    sessionRef.current?.sendPurchaseClosed();
  };

  return (
    // 게임은 화면 전체를 쓴다. 공통 머리말과 좁은 폭(ClientLayout)을 덮는다.
    <div className="fixed inset-0 z-50 overflow-hidden bg-slate-700">
      <div ref={containerRef} className="absolute inset-0 touch-none" />

      {/* 순위표나 알림이 길어도 나가기를 누를 수 있게 맨 위에 둔다 */}
      <div className="absolute top-3 left-3 z-10 flex items-center gap-2">
        {draft ? (
          // 에디터는 정적 파일이라 <Link>로 열 수 없다.
          <a href={editorUrl(gameId)} className={HUD_BUTTON}>
            ← 에디터로
          </a>
        ) : (
          <Link href={gameAppUrl(gameId)} className={HUD_BUTTON}>
            ← 나가기
          </Link>
        )}
        {hud.title && (
          <h1 className="rounded bg-black/50 px-3 py-1 text-sm font-bold text-white">
            {hud.title}
          </h1>
        )}
        {hud.official && (
          <span className="rounded-full bg-sky-200 px-2 text-xs text-sky-900">
            공식
          </span>
        )}
        {draft && (
          <span className="rounded-full bg-amber-200 px-2 text-xs text-amber-900">
            테스트 플레이
          </span>
        )}
        {/* 선생님이 화면을 띄워 둔 채 코드를 다시 불러 줄 수 있게 보여 준다 */}
        {roomCode && (
          <span className="rounded-full bg-violet-200 px-2 text-xs text-violet-900">
            비공개 방 {normalizeRoomCode(roomCode)}
          </span>
        )}
      </div>

      {hud.phase === "playing" && (
        <>
          {/* 화면 글자와 질문은 가운데 1/3을 쓴다. 떠 있으면 순위표는 오른쪽 1/3 안에서 스크롤한다 */}
          <div
            className={`absolute top-3 right-3 max-h-1/2 overflow-auto rounded-lg ${hud.screenText || hud.question || hud.isScriptStopped ? "max-w-[calc(100%/3-1.25rem)]" : "max-w-1/2"}`}
          >
            <Leaderboard rows={hud.rows} myId={hud.myId} />
          </div>

          <div className="pointer-events-none absolute inset-x-0 top-16 flex flex-col items-center gap-2">
            {hud.isScriptStopped && (
              <p
                role="alert"
                className="max-w-1/3 rounded-lg bg-red-800 px-4 py-2 text-center text-white"
              >
                {/* 코드나 친구를 따라 들어온 방은 다시 들어가도 같은 방이다. 들어올 때 이미 멈춰 있었으면 새 방도 멈췄을 수 있다 */}
                {roomCode || roomId || hud.isStoppedOnJoin
                  ? "게임이 오류로 멈췄어요. 이 방에서는 더 진행되지 않아요."
                  : "게임이 오류로 멈췄어요. 나갔다가 다시 들어오면 새로 시작해요."}
              </p>
            )}
            {/* 매초 바뀔 수 있어서, 화면 낭독기가 계속 읽지 않게 role="status" 밖에 둔다 */}
            {hud.screenText && (
              <p className="max-w-1/3 rounded-lg bg-black/55 px-4 py-2 text-center text-lg font-bold break-words whitespace-pre-wrap text-white">
                {hud.screenText}
              </p>
            )}
            {hud.question && (
              <QuestionPanel
                key={hud.question.id}
                question={hud.question}
                onAnswer={(choice) => answer(hud.question!.id, choice)}
              />
            )}
            <div role="status" className="flex flex-col items-center gap-2">
              {hud.toasts.map((toast) => (
                <Toast
                  key={toast.key}
                  text={toast.text}
                  onDone={() => dispatch({ t: "removeToast", key: toast.key })}
                />
              ))}
            </div>
          </div>

          <div className="pointer-events-none absolute bottom-3 left-3 flex w-96 max-w-[calc(100%-1.5rem)] flex-col gap-1 text-sm text-white">
            {hud.chat.map((line) => (
              <p
                key={line.key}
                className="w-fit max-w-full rounded bg-black/45 px-2 py-1 break-all"
              >
                <b className="mr-1 text-amber-200">{line.name}</b>
                {line.text}
              </p>
            ))}
            {isChatOpen && (
              <div className="pointer-events-auto flex flex-col text-black">
                <ChatInput
                  onSend={(text) => sessionRef.current?.sendChat(text)}
                  onClose={() => setIsChatOpen(false)}
                />
              </div>
            )}
            {hud.keyLabels.length > 0 && <KeyLabels labels={hud.keyLabels} />}
            <p className="w-fit rounded bg-black/50 px-3 py-1 text-xs">
              {hud.dimension === "2d"
                ? "← → 또는 A D 이동 · Space 점프 · 휠 줌 · Enter 채팅"
                : "W A S D 이동 · Space 점프 · 드래그 카메라 회전 · 휠 줌 · Enter 채팅"}
            </p>
          </div>

          {hud.purchase && (
            <PurchaseDialog
              offer={hud.purchase}
              onBought={() => {
                dispatch({ t: "msg", text: `${hud.purchase?.name} 구매 완료` });
                closePurchase();
              }}
              onClose={closePurchase}
            />
          )}

          {draft && hud.isConsoleOpen && (
            <div className="absolute right-3 bottom-3">
              <ScriptConsole
                gameId={gameId}
                logs={hud.logs}
                onClose={() => dispatch({ t: "closeConsole" })}
              />
            </div>
          )}
        </>
      )}

      {hud.phase !== "playing" && (
        <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center gap-4 p-4 text-center text-white">
          <p role="status" className="text-lg">
            {hud.phase === "connecting" && "연결 중..."}
            {hud.phase === "reconnecting" &&
              "연결이 끊겨서 다시 연결하고 있어요..."}
            {hud.phase === "failed" && hud.failure}
          </p>
          {hud.needsLogin && (
            <Link
              href={loginHref}
              className={`${HUD_BUTTON} pointer-events-auto text-black`}
            >
              로그인
            </Link>
          )}
          {hud.isGone && (
            <Link
              href={gameListUrl()}
              className={`${HUD_BUTTON} pointer-events-auto text-black`}
            >
              다른 게임 보기
            </Link>
          )}
          {hud.phase === "failed" && !hud.needsLogin && !hud.isGone && (
            <button
              className={`${HUD_BUTTON} pointer-events-auto text-black`}
              onClick={() => setAttempt((n) => n + 1)}
            >
              다시 연결
            </button>
          )}
        </div>
      )}
    </div>
  );
}
