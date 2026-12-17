"use client";

import { useState } from "react";

import { addVocabulary } from "@/domain/vocabulary/api";
import { useAuthContext } from "@/global/auth/hooks/useAuth";

type Props = {
  // 저장할 단어 ID (GameTurnDto.word.id 또는 WordDto.id)
  wordId: number;
  // 접근성 라벨·안내 문구용 단어 이름
  wordName: string;
  // 이미 단어장에 있는 단어면 true (알 수 있을 때만)
  initialSaved?: boolean;
  className?: string;
};

type Status = "idle" | "saving" | "saved" | "error";

// 단어를 단어장에 저장하는 공용 버튼.
// 사용처: ③ 봇 대전 화면의 봇 말풍선, ⑥ 내 기록의 지난 대전 단어
// 단어장은 회원 전용이라 게스트에게는 보이지 않는다. (팀 결정에 따라 로그인 유도로 바꿀 수 있음)
export default function SaveWordButton({
  wordId,
  wordName,
  initialSaved = false,
  className = "",
}: Props) {
  const { isLogin } = useAuthContext();
  const [status, setStatus] = useState<Status>(initialSaved ? "saved" : "idle");
  const [errorMsg, setErrorMsg] = useState("");

  if (!isLogin) return null;

  const save = async () => {
    setStatus("saving");
    const res = await addVocabulary(wordId);

    // 409-2: 이미 단어장에 있음 → 저장된 것과 같게 보여준다.
    if (!res.error || res.error.resultCode === "409-2") {
      setStatus("saved");
      return;
    }

    setErrorMsg(res.error.msg);
    setStatus("error");
  };

  const isSaved = status === "saved";

  return (
    <button
      type="button"
      onClick={save}
      disabled={isSaved || status === "saving"}
      aria-label={isSaved ? `${wordName} 저장됨` : `${wordName} 단어장에 저장`}
      title={status === "error" ? `${errorMsg} 다시 눌러 주세요.` : undefined}
      className={`inline-flex items-center gap-1 rounded border px-2 py-0.5 text-xs whitespace-nowrap disabled:cursor-default ${
        isSaved
          ? "border-yellow-400 bg-yellow-50 text-yellow-700"
          : status === "error"
            ? "border-red-300 text-red-600 hover:bg-red-50"
            : "hover:bg-gray-100"
      } ${className}`}
    >
      {isSaved && "★ 저장됨"}
      {status === "idle" && "☆ 저장"}
      {status === "saving" && "저장 중"}
      {status === "error" && "다시 저장"}
    </button>
  );
}
