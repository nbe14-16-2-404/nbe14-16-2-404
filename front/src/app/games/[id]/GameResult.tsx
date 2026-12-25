"use client";

import Link from "next/link";

import type { GameDto, GameTurnDto } from "@/domain/game/api";
import BotFace from "@/domain/game/components/BotFace";
import SaveWordButton from "@/domain/vocabulary/components/SaveWordButton";
import useSavedWordIds from "@/domain/vocabulary/hooks/useSavedWordIds";

type Props = {
  // 끝난 대전 (status가 FINISHED)
  game: GameDto;
  // 이번 판의 턴 (turnNumber 오름차순)
  turns: GameTurnDto[];
};

// 끝난 이유별 안내 문구
const END_REASON_TEXT: Record<string, string> = {
  NO_WORD: "봇이 단어를 잇지 못했어요",
  SURRENDER: "기권했어요",
  TIMEOUT: "제한 시간 안에 단어를 내지 못했어요",
};

// ④ 결과 화면 (④-1 회원, ④-2 게스트)
// 주소를 따로 두지 않고, 대전 화면(/games/{id})이 끝난 대전을 보여 줄 때 이 화면을 그린다.
// 이렇게 하면 끝난 대전의 주소로 다시 들어오거나 새로고침해도 같은 결과 화면이 나온다.
// 유저 스토리 기준: 승패, 턴 수, 나온 단어 목록을 보여 주고(US-09), 게스트에게는 가입 안내를 보여 준다(US-10).
export default function GameResult({ game, turns }: Props) {
  const isWin = game.result === "WIN";
  // 이미 단어장에 있는 단어는 처음부터 "저장됨"으로 보여 준다. 게스트 대전은 저장 버튼이 없어 묻지 않는다.
  const savedWordIds = useSavedWordIds(
    turns.map((turn) => turn.word.id),
    !game.guest,
  );

  return (
    <div className="flex-grow flex flex-col max-w-md w-full mx-auto p-4 gap-4">
      <div className="flex flex-col gap-1 rounded border p-4 text-center">
        <div className="text-2xl font-bold">{isWin ? "🎉 승리!" : "패배"}</div>
        <div className="text-sm text-gray-500">
          {END_REASON_TEXT[game.endReason] ?? "대전이 끝났어요"}
        </div>
        <div className="text-sm">
          이번 판 <span className="font-bold">{turns.length}</span>턴
        </div>
      </div>

      <div className="flex flex-col gap-2">
        <div className="font-bold">이번 판 단어</div>

        {turns.length === 0 ? (
          <div className="rounded border border-dashed p-3 text-center text-sm text-gray-500">
            나온 단어가 없어요
          </div>
        ) : (
          <ul className="flex flex-col gap-2">
            {turns.map((turn) => (
              <li
                key={turn.turnNumber}
                className="flex items-center gap-2 rounded border p-2"
              >
                <span className="w-8 shrink-0 text-center text-xs text-gray-500">
                  {turn.playerType === "BOT" ? <BotFace /> : "나"}
                </span>
                <div className="min-w-0 flex-grow">
                  <div className="font-bold">{turn.word.name}</div>
                  <div className="truncate text-sm text-gray-500">
                    {turn.word.meaning}
                  </div>
                </div>
                {/* 게스트 대전의 단어는 단어장에 저장하지 않는다(US-11). 그래서 게스트에게는 저장 버튼 대신 아래 가입 안내를 보여 준다. */}
                {/* 대전 중에는 봇 단어만 저장 버튼이 있지만, 결과 화면에서는 내가 낸 단어도 뜻을 다시 보고 저장할 수 있게 모든 단어에 단다. */}
                {!game.guest && (
                  <SaveWordButton
                    wordId={turn.word.id}
                    wordName={turn.word.name}
                    initialSaved={savedWordIds.has(turn.word.id)}
                  />
                )}
              </li>
            ))}
          </ul>
        )}
      </div>

      {game.guest && (
        // US-10: 게스트 결과 화면에 가입하면 좋은 점과 가입 버튼을 보여 준다.
        <div className="flex flex-col gap-2 rounded border p-3 text-center">
          <div className="text-sm">가입하면 전적과 단어장이 저장됩니다</div>
          <Link
            href="/members/join"
            className="rounded border p-2 hover:bg-gray-100"
          >
            회원가입
          </Link>
        </div>
      )}

      <div className="flex gap-2">
        {/* 대전 시작 화면으로 보낸다. 새 대전은 그 화면에서 시작 버튼을 눌러 만든다. */}
        <Link
          href="/games"
          className="flex-grow rounded bg-gray-700 p-2 text-center text-white"
        >
          다시 하기
        </Link>
        {!game.guest && (
          <Link
            href="/vocabularies"
            className="flex-grow rounded border p-2 text-center hover:bg-gray-100"
          >
            단어장 보기
          </Link>
        )}
      </div>
    </div>
  );
}
