import { useEffect, useRef } from "react";

import type { Question } from "../messages";

// 앞 질문의 버튼을 두 번 눌렀을 때 두 번째 클릭이 바로 이어 뜬 질문에 답하지 않게, 뜬 직후의 클릭은 받지 않는다.
const IGNORE_CLICK_MS = 300;

// 스크립트가 player.ask로 띄운 질문. 창으로 막지 않아서 떠 있는 동안에도 움직일 수 있다.
export function QuestionPanel({
  question,
  onAnswer,
}: {
  question: Question;
  onAnswer: (choice: number) => void;
}) {
  const shownAtRef = useRef(0);

  useEffect(() => {
    shownAtRef.current = performance.now();
  }, []);

  return (
    <div
      role="group"
      aria-labelledby="question-text"
      className="pointer-events-auto max-h-[calc(100vh-12rem)] w-80 max-w-1/3 overflow-auto rounded-lg bg-black/70 p-3 text-white"
    >
      <p
        id="question-text"
        className="text-center font-bold break-words whitespace-pre-wrap"
      >
        {question.text}
      </p>
      <div className="mt-3 flex flex-col gap-2">
        {question.choices.map((choice, i) => (
          <button
            key={i}
            className="rounded bg-white px-3 py-2 text-sm break-words text-black hover:bg-amber-100"
            // 버튼에 포커스가 남으면 이어 뜬 질문에서 점프 키(Space)가 답이 된다. Tab으로 고르는 것은 그대로 된다
            onMouseDown={(e) => e.preventDefault()}
            onClick={(e) => {
              if (e.timeStamp - shownAtRef.current >= IGNORE_CLICK_MS)
                onAnswer(i);
            }}
          >
            {choice}
          </button>
        ))}
      </div>
    </div>
  );
}
