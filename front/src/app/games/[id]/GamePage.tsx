"use client";

import { useParams, useRouter } from "next/navigation";

import { useCallback, useEffect, useRef, useState } from "react";

import {
  type GameDto,
  NETWORK_ERROR_CODE,
  submitWord,
} from "@/domain/game/api";
import BattleScene3D from "@/domain/game/components/BattleScene3D";
import BotFace from "@/domain/game/components/BotFace";
import WordInputForm from "@/domain/game/components/WordInputForm";
import useViewMode, { setViewMode } from "@/domain/game/hooks/useViewMode";
import { formatNextChars } from "@/domain/game/nextChars";
import {
  GAME_ALREADY_FINISHED,
  type RejectReason,
  toRejectReason,
} from "@/domain/game/rejectReason";
import SaveWordButton from "@/domain/vocabulary/components/SaveWordButton";
import useSavedWordIds from "@/domain/vocabulary/hooks/useSavedWordIds";
import client from "@/global/backend/client";

import GameResult from "./GameResult";

// 제한 시간에 걸렸을 때 단어 제출 API가 주는 resultCode. 받으면 timeout API로 대전을 끝낸다.
const SUBMIT_TOO_LATE = "400-7";

// 남은 시간이 이 초 이하면 타이머를 빨갛게 보여 준다.
const WARNING_SECONDS = 5;

// 서버가 준 남은 시간(밀리초)을 이 브라우저 기준 마감 시각(ms)으로 바꾼다. 끝난 대전이면 null
// 서버의 마감 시각을 그대로 쓰지 않는 이유: 사용자 PC 시계가 서버와 몇 초 틀려도 타이머가 맞게 하기 위함
// 생성된 타입은 remainingMillis를 숫자로만 알지만, 끝난 대전이면 서버가 null을 보내므로 null도 확인한다.
function toDeadline(game: GameDto): number | null {
  return game.remainingMillis == null
    ? null
    : Date.now() + game.remainingMillis;
}

// ③ 봇 대전 화면 본체. 주소의 대전 id를 useParams()로 읽으므로 page.tsx에서 Suspense로 감싼다.
// 대전이 끝나면 같은 주소에서 ④ 결과 화면(GameResult)을 그린다.
export default function GamePage() {
  const router = useRouter();
  const params = useParams<{ id: string }>();
  const gameId = Number(params.id);

  const [game, setGame] = useState<GameDto | null>(null);
  const [isSurrendering, setIsSurrendering] = useState(false);
  // 2D(말풍선 목록만) 또는 3D(장면 + 말풍선 목록). 처음에는 2D이고, 고른 값은 이 브라우저에 기억한다.
  const viewMode = useViewMode();

  // 턴 제한 시간 타이머.
  // deadline: 이번 턴이 끝나는 시각(이 브라우저 기준 ms). 서버 응답을 받을 때마다 남은 시간으로 다시 맞춘다.
  // now: 화면을 다시 그리기 위해 주기적으로 갱신하는 현재 시각
  const [deadline, setDeadline] = useState<number | null>(null);
  const [now, setNow] = useState(() => Date.now());
  // 단어 제출 응답을 기다리는 동안의 남은 시간. 값이 있으면 타이머를 멈춰 이 값을 보여 준다.
  // 봇이 답하는 시간은 서버가 사용자 시간으로 세지 않으므로, 기다리는 동안 화면에서도 줄이지 않는다.
  const [frozenSeconds, setFrozenSeconds] = useState<number | null>(null);
  // timeout API를 이미 보냈는지. 0초에서 다시 그려질 때마다 중복으로 보내지 않기 위함
  const isTimingOutRef = useRef(false);
  // 단어 제출 응답을 기다리는 중인지. 그동안은 0초가 돼도 timeout API를 보내지 않는다(그 사이 봇이 답하면 시간이 새로 시작된다).
  const isSubmittingRef = useRef(false);

  // 서버가 준 대전 상태로 화면과 타이머를 함께 바꾼다.
  const applyGame = useCallback((next: GameDto) => {
    setGame(next);
    setDeadline(toDeadline(next));
  }, []);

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

        // 응답에 지금까지의 턴(turns)과 남은 시간이 들어 있어, 새로고침해도 이전 턴과 타이머를 다시 그린다.
        applyGame(res.data);
      })
      .catch(() => {
        // 서버가 꺼져 있거나 네트워크 오류일 때 "불러오는 중..."에서 멈추지 않게 한다.
        alert("대전 정보를 불러오지 못했어요. 잠시 후 다시 시도해 주세요.");
        router.replace("/games");
      });
  }, [gameId, router, applyGame]);

  // 시간 초과 API를 부른다. 서버가 제한 시간을 다시 판정해서, 지났으면 패배로 끝낸 대전을,
  // 아직 남았으면(화면 타이머가 빨랐던 경우) 남은 시간이 담긴 대전을 돌려준다. 어느 쪽이든 그 상태로 화면을 바꾼다.
  const timeoutGame = useCallback(async () => {
    if (isTimingOutRef.current) return;
    isTimingOutRef.current = true;

    // 실패하면 0.25초마다 다시 보내지 않도록 3초 뒤에 다시 시도한다.
    const retryLater = () => {
      setTimeout(() => {
        isTimingOutRef.current = false;
      }, 3000);
    };

    try {
      const res = await client.POST("/api/v1/games/{id}/timeout", {
        params: { path: { id: gameId } },
      });

      if (res.data) {
        applyGame(res.data.data);
        isTimingOutRef.current = false;
        return;
      }

      // 400-6: 다른 탭에서 기권하는 등으로 이미 끝났다. 대전을 다시 불러 결과 화면을 보여 준다.
      if (res.error?.resultCode === GAME_ALREADY_FINISHED) {
        const latest = await client.GET("/api/v1/games/{id}", {
          params: { path: { id: gameId } },
        });
        if (latest.data) applyGame(latest.data);
        isTimingOutRef.current = false;
        return;
      }

      // 서버 오류 등. 타이머는 0초로 남고, 잠시 뒤 다시 시도한다.
      retryLater();
    } catch {
      // 네트워크 오류. 타이머는 0초로 남고, 잠시 뒤 다시 시도한다.
      retryLater();
    }
  }, [gameId, applyGame]);

  // 진행 중인 대전이면 0.25초마다 현재 시각을 갱신해 타이머를 다시 그리고, 마감이 지나면 서버에 시간 초과를 알린다.
  // 1초가 아니라 0.25초인 이유: 초가 바뀌는 순간과 어긋나 숫자가 늦게 바뀌어 보이지 않게 하기 위함
  // 끝난 대전은 deadline이 null이라 타이머가 돌지 않는다.
  useEffect(() => {
    if (deadline == null) return;

    const timer = setInterval(() => {
      const current = Date.now();
      setNow(current);

      if (current >= deadline && !isSubmittingRef.current) {
        void timeoutGame();
      }
    }, 250);

    return () => clearInterval(timer);
  }, [deadline, timeoutGame]);

  const remainingSeconds =
    frozenSeconds ??
    (deadline == null ? null : Math.max(0, Math.ceil((deadline - now) / 1000)));

  // 봇 단어 중 이미 단어장에 있는 것은 처음부터 "저장됨"으로 보여 준다.
  // 훅이라 아래 조기 반환보다 먼저 부른다. 끝난 대전은 결과 화면(GameResult)이 따로 묻는다.
  const savedWordIds = useSavedWordIds(
    (game?.turns ?? [])
      .filter((turn) => turn.playerType === "BOT")
      .map((turn) => turn.word.id),
    !!game && !game.guest && game.status !== "FINISHED",
  );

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

  // 다음에 이을 수 있는 글자는 서버가 준 값(game.nextChars, 첫 턴이면 빈 목록)을 쓴다.
  // 두음법칙으로 바뀐 글자("력" → "역")도 서버가 담아 주므로 화면에서 따로 계산하지 않는다.
  // 프론트(Vercel)와 백엔드는 따로 배포된다. 프론트가 먼저 배포되거나 백엔드만 롤백되면 응답에 nextChars가 없으므로,
  // 그때는 예전 필드(nextChar) 한 글자로 대신 보여 줘서 화면이 깨지지 않게 한다.
  const nextChars = game.nextChars ?? (game.nextChar ? [game.nextChar] : []);

  // 3D 장면의 말풍선에 띄울, 양쪽이 마지막으로 낸 단어
  // findLast 대신 뒤집어서 찾는다. findLast가 없는 오래된 브라우저에서도 화면이 깨지지 않게 하기 위함
  const lastWordOf = (isBot: boolean) =>
    [...turns].reverse().find((turn) => (turn.playerType === "BOT") === isBot)
      ?.word.name ?? null;

  // 이 기기에서 3D를 그릴 수 없으면 2D로 돌려놓는다. 대전은 2D 화면으로 계속할 수 있다.
  const handle3DUnavailable = () => {
    setViewMode("2d");
    alert("이 기기에서는 3D 화면을 쓸 수 없어 2D 화면으로 바꿨어요.");
  };

  // 단어 입력 영역(WordInputForm)이 부른다. 받아들여지면 null, 거절되면 화면에 보여 줄 사유를 돌려준다.
  const submit = async (name: string): Promise<RejectReason | null> => {
    // 응답을 기다리는 동안 타이머를 멈춘다. 응답이 오면 어떤 경우든 아래 finally에서 다시 움직인다.
    setFrozenSeconds(remainingSeconds);
    isSubmittingRef.current = true;

    try {
      return await submitAndApply(name);
    } finally {
      isSubmittingRef.current = false;
      setFrozenSeconds(null);
    }
  };

  const submitAndApply = async (name: string): Promise<RejectReason | null> => {
    const res = await submitWord(gameId, name);

    if (res.ok) {
      // 내 턴·봇 턴이 들어간 턴 목록, 다음 글자, 끝났는지·승패까지 서버가 준 대전 상태를 그대로 쓴다.
      // 봇이 단어를 잇지 못하면 game이 끝난 상태로 와서, 다시 그릴 때 결과 화면으로 바뀐다.
      // 단, 이미 끝난 대전이면 덮어쓰지 않는다. 봇 응답을 기다리는 2~4초 사이에 기권하면
      // 기권 응답(끝남)이 먼저 오고 제출 응답(진행 중)이 늦게 와서, 끝난 대전이 진행 중 화면으로 돌아갈 수 있기 때문이다.
      // 함수로 넘겨야 이 응답이 도착한 시점의 최신 상태(prev)를 보고 판단할 수 있다.
      // 봇이 답했으면 응답의 남은 시간이 새 턴 기준(20초)이라, 타이머도 그 값으로 다시 맞춘다.
      const next = res.data.game;
      setGame((prev) => (prev?.status === "FINISHED" ? prev : next));
      // 위에서 끝난 대전을 그대로 두는 경우에도 타이머 값은 바뀌지만, 그때는 결과 화면이 보이고
      // 아래 시간 초과 처리도 진행 중인 대전에서만 동작하므로 문제가 없다.
      setDeadline(toDeadline(next));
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
        if (latest.data) applyGame(latest.data);
      } catch {
        // 화면은 진행 중으로 남지만 "이미 끝난 대전이에요"가 보이므로, 사용자가 새로고침하면 결과 화면이 나온다.
      }
    }

    // 400-7: 제한 시간이 지난 뒤 낸 단어라 거절됐다. 서버에 시간 초과를 알려 패배로 끝내고 결과 화면을 보여 준다.
    if (res.resultCode === SUBMIT_TOO_LATE) {
      await timeoutGame();
      return null;
    }

    // 서버 오류(5xx)나 네트워크 오류: 서버가 이번 턴 시간을 새로 줬을 수 있으므로 대전을 다시 불러 타이머를 맞춘다.
    // 규칙 위반(400-x)은 서버 시간도 그대로 흐르므로 타이머를 그대로 둔다.
    if (
      res.resultCode.startsWith("5") ||
      res.resultCode === NETWORK_ERROR_CODE
    ) {
      try {
        const latest = await client.GET("/api/v1/games/{id}", {
          params: { path: { id: gameId } },
        });
        if (latest.data) applyGame(latest.data);
      } catch {
        // 다시 부르지 못해도 거절 사유는 보여 준다. 타이머는 이전 값으로 계속 간다.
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

        applyGame(res.data.data);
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
        {remainingSeconds != null && (
          // aria-live: 화면 낭독기가 남은 시간을 읽어 준다. 1초마다 읽으면 시끄러우므로 polite로 둔다.
          <div
            aria-live="polite"
            className={`text-lg font-bold tabular-nums ${
              remainingSeconds <= WARNING_SECONDS ? "text-red-600" : ""
            }`}
          >
            ⏱ {remainingSeconds}초
          </div>
        )}
        <div className="flex items-center gap-2">
          {/* 느린 기기에서는 2D로 바꿔 끝까지 대전할 수 있다. 바꿔도 대전 상태와 타이머는 그대로다. */}
          <button
            className="rounded border px-3 py-1"
            onClick={() => setViewMode(viewMode === "3d" ? "2d" : "3d")}
          >
            {viewMode === "3d" ? "2D로 보기" : "3D로 보기"}
          </button>
          <button
            className="rounded border px-3 py-1 disabled:opacity-50"
            onClick={surrender}
            disabled={isSurrendering}
          >
            기권
          </button>
        </div>
      </div>

      {viewMode === "3d" && (
        <BattleScene3D
          userWord={lastWordOf(false)}
          botWord={lastWordOf(true)}
          onUnavailable={handle3DUnavailable}
        />
      )}

      <div className="rounded border p-3 text-center">
        {nextChars.length > 0 ? (
          <>
            <div className="text-sm text-gray-500">다음 단어는</div>
            <div>
              <span className="text-2xl font-bold">
                {formatNextChars(nextChars)}
              </span>{" "}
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
                <div className="flex items-center gap-2">
                  <BotFace />
                  {turn.word.name}
                </div>
                <div className="truncate text-sm text-gray-500">
                  {turn.word.meaning}
                </div>
              </div>
              <SaveWordButton
                wordId={turn.word.id}
                wordName={turn.word.name}
                initialSaved={savedWordIds.has(turn.word.id)}
              />
            </div>
          ) : (
            <div key={turn.turnNumber} className="flex justify-end">
              <div className="rounded border px-3 py-2">{turn.word.name}</div>
            </div>
          ),
        )}
      </div>

      <WordInputForm nextChars={nextChars} onSubmit={submit} />
    </div>
  );
}
