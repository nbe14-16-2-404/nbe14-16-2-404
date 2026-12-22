"use client";

import { useRef, useState } from "react";

import { formatNextChars } from "@/domain/game/nextChars";
import {
  EMPTY_WORD_REASON,
  type RejectReason,
  UNKNOWN_REJECT_REASON,
} from "@/domain/game/rejectReason";

type Props = {
  // 다음 단어가 시작할 수 있는 글자들 (두음법칙 글자 포함). 첫 턴이면 빈 목록. 입력창 안내 문구에 쓴다.
  nextChars: string[];
  // 단어를 낸다. 거절되면 사유를, 받아들여지면 null을 돌려준다.
  // API 호출과 대전 상태 갱신은 대전 화면이 하고, 이 컴포넌트는 입력과 거절 사유 표시만 맡는다.
  onSubmit: (name: string) => Promise<RejectReason | null>;
};

/**
 * ③ 봇 대전 화면의 단어 입력 영역: 입력창, 제출 버튼, 거절 사유.
 * 대전 화면(GamePage)과 파일을 나눠, 화면 담당자와 입력 영역 담당자가 같은 파일을 동시에 고치지 않게 한다.
 */
export default function WordInputForm({ nextChars, onSubmit }: Props) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [reason, setReason] = useState<RejectReason | null>(null);

  const handleSubmit = async (e: React.SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();
    // 제출 중이면 다시 보내지 않는다 (더블클릭·엔터 연타 방지).
    if (isSubmitting) return;

    const input = inputRef.current;
    if (!input) return;

    const name = input.value.trim();
    // 빈칸은 서버에 보내지 않고 바로 안내한다. 서버도 400-1로 막지만 요청을 아낀다.
    if (name.length === 0) {
      setReason(EMPTY_WORD_REASON);
      input.focus();
      return;
    }

    setIsSubmitting(true);
    setReason(null);

    let rejectReason: RejectReason | null;
    try {
      rejectReason = await onSubmit(name);
    } catch {
      // 이 컴포넌트는 부모(onSubmit)가 어떻게 동작하는지 모른다. 부모가 예외를 던져도 아래에서 잠금을 풀어야 한다.
      // 그러지 않으면 버튼이 "확인 중"에 멈추고 입력창이 잠긴 채로 남아, 새로고침 말고는 풀 방법이 없다.
      rejectReason = UNKNOWN_REJECT_REASON;
    }

    setIsSubmitting(false);
    setReason(rejectReason);

    if (rejectReason) {
      // 거절되면 입력을 지우지 않고 전체 선택한다. 고쳐 쓰거나 바로 새로 칠 수 있게 하기 위해서다.
      // 제출하는 동안 입력창을 막았다가 풀었으므로, 다시 포커스를 준 뒤에 선택한다.
      input.focus();
      input.select();
      return;
    }

    input.value = "";
    input.focus();
  };

  return (
    <div className="flex flex-col gap-2">
      {reason && (
        // role="alert": 화면 낭독기가 거절 사유를 바로 읽어 준다.
        <div role="alert" className="rounded border border-dashed p-2 text-sm">
          <div className="font-bold">⚠ {reason.title}</div>
          <div className="text-gray-600">{reason.detail}</div>
        </div>
      )}

      <form className="flex gap-2" onSubmit={handleSubmit}>
        <input
          ref={inputRef}
          className="flex-grow rounded border p-2"
          type="text"
          aria-label="단어 입력"
          placeholder={
            nextChars.length > 0
              ? `${formatNextChars(nextChars)}(으)로 시작하는 단어`
              : "단어 입력"
          }
          // 서버는 길이 상한을 두지 않지만, 30자가 넘는 명사는 사전에 없으므로 여기서 끊는다.
          maxLength={30}
          autoComplete="off"
          autoFocus
          disabled={isSubmitting}
        />
        <button
          className="rounded bg-gray-700 px-4 text-white disabled:opacity-50"
          disabled={isSubmitting}
        >
          {isSubmitting ? "확인 중" : "제출"}
        </button>
      </form>
    </div>
  );
}
