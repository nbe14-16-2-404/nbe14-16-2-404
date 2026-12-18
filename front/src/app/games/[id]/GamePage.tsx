"use client";

import { useParams, useRouter } from "next/navigation";

import { useEffect, useRef, useState } from "react";

import SaveWordButton from "@/domain/vocabulary/components/SaveWordButton";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

import {
  type GameTurnDto,
  MOCK_SAVE_DISABLED_REASON,
  submitWord,
} from "./mockTurnApi";

type GameDto = components["schemas"]["GameDto"];

// ③ 봇 대전 화면 본체. 주소의 대전 id를 useParams()로 읽으므로 page.tsx에서 Suspense로 감싼다.
export default function GamePage() {
  const router = useRouter();
  const params = useParams<{ id: string }>();
  const gameId = Number(params.id);

  const [game, setGame] = useState<GameDto | null>(null);
  const [turns, setTurns] = useState<GameTurnDto[]>([]);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [isSurrendering, setIsSurrendering] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    // /games/abc처럼 숫자가 아닌 주소면 요청하지 않고 대전 시작 화면으로 보낸다.
    if (!Number.isInteger(gameId) || gameId <= 0) {
      router.replace("/games");
      return;
    }

    client
      .GET("/api/v1/games/{id}", { params: { path: { id: gameId } } })
      .then((res) => {
        if (res.error) {
          // 403-2(본인의 대전이 아님), 404-1(없는 대전)
          alert(res.error.msg);
          router.replace("/games");
          return;
        }

        setGame(res.data);
      })
      .catch(() => {
        // 서버가 꺼져 있거나 네트워크 오류일 때 "불러오는 중..."에서 멈추지 않게 한다.
        alert("대전 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.");
        router.replace("/games");
      });
  }, [gameId, router]);

  if (!game)
    return (
      <div className="flex-grow flex items-center justify-center">
        불러오는 중...
      </div>
    );

  const isFinished = game.status === "FINISHED";
  const lastWord = turns.at(-1)?.word.name;
  const nextChar = lastWord?.at(-1);

  const handleSubmit = (e: React.SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();
    // 제출 중이거나 끝난 대전이면 다시 보내지 않는다 (더블클릭 방지)
    if (isSubmitting || isFinished) return;

    const input = inputRef.current;
    if (!input || input.value.trim().length === 0) return;

    setIsSubmitting(true);
    setErrorMsg(null);

    submitWord(game, input.value)
      .then((res) => {
        setIsSubmitting(false);

        if (!res.ok) {
          // 400-2 앞 글자, 400-3 중복, 400-4 글자 수, 400-5 사전에 없음, 400-6 이미 끝난 대전
          setErrorMsg(res.msg);
          input.focus();
          return;
        }

        setTurns((prev) => [
          ...prev,
          res.userTurn,
          ...(res.botTurn ? [res.botTurn] : []),
        ]);
        input.value = "";
        input.focus();

        // 대전 상태(끝났는지, 승패)는 서버가 준 값을 그대로 쓴다.
        setGame(res.game);
      })
      .catch(() => {
        setIsSubmitting(false);
        setErrorMsg("단어를 보내지 못했어요. 잠시 후 다시 시도해 주세요.");
      });
  };

  const surrender = () => {
    if (isSurrendering || isFinished) return;
    if (!confirm("기권하면 패배로 기록돼요. 기권할까요?")) return;

    setIsSurrendering(true);

    client
      .POST("/api/v1/games/{id}/surrender", {
        params: { path: { id: gameId } },
      })
      .then((res) => {
        setIsSurrendering(false);

        if (res.error) {
          alert(res.error.msg);
          return;
        }

        setGame(res.data.data);
      })
      .catch(() => {
        setIsSurrendering(false);
        alert("기권하지 못했어요. 잠시 후 다시 시도해 주세요.");
      });
  };

  return (
    <div className="flex-grow flex flex-col max-w-md w-full mx-auto p-4 gap-3">
      <div className="flex items-center justify-between border-b border-dashed pb-2">
        <div className="flex items-center gap-2 font-bold">
          턴 {turns.length + 1}
          {game.guest && (
            <span className="rounded border px-1 text-xs font-normal text-gray-500">
              게스트
            </span>
          )}
        </div>
        <button
          className="rounded border px-3 py-1 disabled:opacity-50"
          onClick={surrender}
          disabled={isFinished || isSurrendering}
        >
          기권
        </button>
      </div>

      {!isFinished && (
        <div className="rounded border p-3 text-center">
          {nextChar ? (
            <>
              <div className="text-sm text-gray-500">다음 단어는</div>
              <div>
                <span className="text-2xl font-bold">
                  &quot;{nextChar}&quot;
                </span>{" "}
                로 시작
              </div>
            </>
          ) : (
            <div className="text-gray-500">아무 단어로 시작해 보세요</div>
          )}
        </div>
      )}

      <div className="flex-grow flex flex-col gap-2 overflow-y-auto">
        {turns.map((turn) =>
          turn.playerType === "BOT" ? (
            <div key={turn.turnNumber} className="flex items-center gap-2">
              <div className="max-w-[70%] rounded bg-gray-100 p-2">
                <div>🤖 {turn.word.name}</div>
                <div className="truncate text-sm text-gray-500">
                  {turn.word.meaning}
                </div>
              </div>
              <SaveWordButton
                wordId={turn.word.id}
                wordName={turn.word.name}
                disabledReason={MOCK_SAVE_DISABLED_REASON}
              />
            </div>
          ) : (
            <div key={turn.turnNumber} className="flex justify-end">
              <div className="rounded border px-3 py-2">{turn.word.name}</div>
            </div>
          ),
        )}
      </div>

      {isFinished ? (
        // TODO(결과 화면): 결과 화면(④)이 생기면 이 영역 대신 결과 화면으로 이동한다.
        <div className="flex flex-col gap-2 rounded border p-3 text-center">
          <div className="text-lg font-bold">
            {game.result === "WIN" ? "🎉 승리!" : "패배"}
          </div>
          <div className="text-sm text-gray-500">
            {game.endReason === "NO_WORD"
              ? "봇이 단어를 잇지 못했어요"
              : "기권했어요"}
          </div>
          <button
            className="rounded bg-gray-700 p-2 text-white"
            onClick={() => router.push("/games")}
          >
            다시 하기
          </button>
        </div>
      ) : (
        <>
          {errorMsg && (
            <div className="rounded border border-dashed p-2 text-sm">
              ⚠ {errorMsg}
            </div>
          )}

          <form className="flex gap-2" onSubmit={handleSubmit}>
            <input
              ref={inputRef}
              className="flex-grow rounded border p-2"
              type="text"
              placeholder="단어 입력"
              autoFocus
              disabled={isSubmitting}
            />
            <button
              className="rounded bg-gray-700 px-4 text-white disabled:opacity-50"
              disabled={isSubmitting}
            >
              제출
            </button>
          </form>
        </>
      )}
    </div>
  );
}
