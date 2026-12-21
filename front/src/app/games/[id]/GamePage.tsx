"use client";

import { useParams, useRouter } from "next/navigation";

import { useEffect, useState } from "react";

import { type GameDto, submitWord } from "@/domain/game/api";
import WordInputForm from "@/domain/game/components/WordInputForm";
import {
  GAME_ALREADY_FINISHED,
  type RejectReason,
  toRejectReason,
} from "@/domain/game/rejectReason";
import SaveWordButton from "@/domain/vocabulary/components/SaveWordButton";
import client from "@/global/backend/client";

import GameResult from "./GameResult";

// ③ 봇 대전 화면 본체. 주소의 대전 id를 useParams()로 읽으므로 page.tsx에서 Suspense로 감싼다.
// 대전이 끝나면 같은 주소에서 ④ 결과 화면(GameResult)을 그린다.
export default function GamePage() {
  const router = useRouter();
  const params = useParams<{ id: string }>();
  const gameId = Number(params.id);

  const [game, setGame] = useState<GameDto | null>(null);
  const [isSurrendering, setIsSurrendering] = useState(false);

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

        // 응답에 지금까지의 턴(turns)이 들어 있어, 새로고침해도 이전 턴을 다시 그린다.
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
  // 화면에 그릴 턴은 서버가 준 값(game.turns)을 그대로 쓴다.
  // 대전 조회·단어 제출·기권 응답이 모두 지금까지의 턴을 담아 오므로 화면에서 따로 쌓지 않는다.
  const turns = game.turns;

  // 끝난 대전이면 결과 화면을 보여 준다. 끝난 대전의 주소로 들어오거나 새로고침한 경우도 여기서 같이 처리된다.
  if (isFinished) return <GameResult game={game} turns={turns} />;

  // 다음에 이어야 할 글자는 서버가 준 값(game.nextChar, 첫 턴이면 null)을 쓴다. 화면에서 따로 계산하지 않는다.
  const nextChar = game.nextChar;

  // 단어 입력 영역(WordInputForm)이 부른다. 받아들여지면 null, 거절되면 화면에 보여 줄 사유를 돌려준다.
  const submit = async (name: string): Promise<RejectReason | null> => {
    const res = await submitWord(gameId, name);

    if (res.ok) {
      // 내 턴·봇 턴이 들어간 턴 목록, 다음 글자, 끝났는지·승패까지 서버가 준 대전 상태를 그대로 쓴다.
      // 봇이 단어를 잇지 못하면 game이 끝난 상태로 와서, 다시 그릴 때 결과 화면으로 바뀐다.
      // 단, 이미 끝난 대전이면 덮어쓰지 않는다. 봇 응답을 기다리는 2~4초 사이에 기권하면
      // 기권 응답(끝남)이 먼저 오고 제출 응답(진행 중)이 늦게 와서, 끝난 대전이 진행 중 화면으로 돌아갈 수 있기 때문이다.
      // 함수로 넘겨야 이 응답이 도착한 시점의 최신 상태(prev)를 보고 판단할 수 있다.
      const next = res.data.game;
      setGame((prev) => (prev?.status === "FINISHED" ? prev : next));
      return null;
    }

    // 403-2(본인의 대전이 아님), 404-1(없는 대전): 이 화면에서 더 할 수 있는 일이 없어 대전 시작 화면으로 보낸다.
    if (res.resultCode === "403-2" || res.resultCode === "404-1") {
      alert(res.msg);
      router.replace("/games");
      return null;
    }

    // 400-6: 다른 탭에서 기권하는 등으로 대전이 이미 끝났다. 대전을 다시 불러 결과 화면을 보여 준다.
    // 다시 부르기가 실패해도(네트워크 오류 등) 예외를 밖으로 던지지 않는다. 거절 사유는 그대로 보여 주면 된다.
    if (res.resultCode === GAME_ALREADY_FINISHED) {
      try {
        const latest = await client.GET("/api/v1/games/{id}", {
          params: { path: { id: gameId } },
        });
        if (latest.data) setGame(latest.data);
      } catch {
        // 화면은 진행 중으로 남지만 "이미 끝난 대전이에요"가 보이므로, 사용자가 새로고침하면 결과 화면이 나온다.
      }
    }

    return toRejectReason(res.resultCode, res.msg);
  };

  const surrender = () => {
    if (isSurrendering) return;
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
          disabled={isSurrendering}
        >
          기권
        </button>
      </div>

      <div className="rounded border p-3 text-center">
        {nextChar ? (
          <>
            <div className="text-sm text-gray-500">다음 단어는</div>
            <div>
              <span className="text-2xl font-bold">&quot;{nextChar}&quot;</span>{" "}
              로 시작
            </div>
          </>
        ) : (
          <div className="text-gray-500">아무 단어로 시작해 보세요</div>
        )}
      </div>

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
              <SaveWordButton wordId={turn.word.id} wordName={turn.word.name} />
            </div>
          ) : (
            <div key={turn.turnNumber} className="flex justify-end">
              <div className="rounded border px-3 py-2">{turn.word.name}</div>
            </div>
          ),
        )}
      </div>

      <WordInputForm nextChar={nextChar} onSubmit={submit} />
    </div>
  );
}
