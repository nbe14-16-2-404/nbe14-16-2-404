"use client";

import { useEffect, useRef, useState } from "react";

import { addVocabulary } from "@/domain/vocabulary/api";
import { ALREADY_IN_VOCABULARY } from "@/domain/vocabulary/types";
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
  const initialStatus: Status = initialSaved ? "saved" : "idle";
  const [status, setStatus] = useState<Status>(initialStatus);
  const [errorMsg, setErrorMsg] = useState("");

  // 같은 자리의 버튼이 다른 단어를 보여 주게 되면(예: ③ 봇이 낸 단어가 바뀜) 상태를 처음으로 되돌린다.
  // 렌더 중에 비교해서 바로 고쳐야 앞 단어의 "저장됨"이 한 번도 보이지 않는다.
  const [shownWordId, setShownWordId] = useState(wordId);
  if (shownWordId !== wordId) {
    setShownWordId(wordId);
    setStatus(initialStatus);
    setErrorMsg("");
  }

  // 저장 요청 중에 단어가 바뀌면, 늦게 온 앞 단어의 응답이 새 단어 상태를 바꾸지 않게 한다.
  const currentWordId = useRef(wordId);
  useEffect(() => {
    currentWordId.current = wordId;
  }, [wordId]);

  if (!isLogin) return null;

  const save = async () => {
    const savingWordId = wordId;
    setStatus("saving");
    const res = await addVocabulary(savingWordId);
    if (currentWordId.current !== savingWordId) return;

    // 409-2: 이미 단어장에 있음 → 저장된 것과 같게 보여준다.
    if (!res.error || res.error.resultCode === ALREADY_IN_VOCABULARY) {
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
      <FloppyDiskIcon />
      {isSaved && "저장됨"}
      {status === "idle" && "저장"}
      {status === "saving" && "저장 중"}
      {status === "error" && "다시 저장"}
    </button>
  );
}

// 플로피디스크 모양 저장 아이콘. 글자색(currentColor)을 따른다.
function FloppyDiskIcon() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={2}
      strokeLinecap="round"
      strokeLinejoin="round"
      className="size-3.5 shrink-0"
    >
      <path d="M5 3h11l5 5v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z" />
      <path d="M7 3v5h8V3" />
      <rect x="7" y="13" width="10" height="8" />
    </svg>
  );
}
