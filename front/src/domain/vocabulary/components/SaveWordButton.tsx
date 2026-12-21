"use client";

import Link from "next/link";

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
  // 값이 있으면 버튼을 막고 이 문구를 안내한다. (예: 아직 실제 단어 id를 모를 때)
  disabledReason?: string;
  // 새로 저장됐을 때 부른다. (예: ⑤ 단어장 화면에서 직접 추가한 뒤 목록 새로고침)
  onSaved?: () => void;
  className?: string;
};

type Status = "idle" | "saving" | "saved" | "error";

// 단어를 단어장에 저장하는 공용 버튼.
// 사용처: ③ 봇 대전 화면의 봇 말풍선, ④ 결과 화면의 단어, ⑤ 단어장 화면의 직접 추가 검색 결과
// 단어장은 회원 전용이다. 게스트가 누르면 저장 대신 로그인 안내를 보여 준다.
export default function SaveWordButton({
  wordId,
  wordName,
  initialSaved = false,
  disabledReason,
  onSaved,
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

  // 저장 여부는 버튼이 그려진 뒤에 조회돼 늦게 true로 바뀔 수 있다(useSavedWordIds). 그때 아직 누르지 않은 버튼만 "저장됨"으로 바꾼다.
  const [shownInitialSaved, setShownInitialSaved] = useState(initialSaved);
  if (shownInitialSaved !== initialSaved) {
    setShownInitialSaved(initialSaved);
    if (initialSaved && status === "idle") setStatus("saved");
  }

  // 저장 요청 중에 단어가 바뀌면, 늦게 온 앞 단어의 응답이 새 단어 상태를 바꾸지 않게 한다.
  const currentWordId = useRef(wordId);
  useEffect(() => {
    currentWordId.current = wordId;
  }, [wordId]);

  if (!isLogin) return <GuestSaveButton className={className} />;

  if (disabledReason) {
    // 막힌 버튼에는 마우스를 올려도 title이 안 뜨는 브라우저가 있어서, 감싼 span에 안내를 단다.
    return (
      <span title={disabledReason} className="inline-flex">
        <button
          type="button"
          disabled
          aria-label={`${wordName} 저장 (${disabledReason})`}
          className={`inline-flex items-center gap-1 rounded border px-2 py-0.5 text-xs whitespace-nowrap opacity-40 cursor-not-allowed ${className}`}
        >
          <FloppyDiskIcon />
          저장
        </button>
      </span>
    );
  }

  const save = async () => {
    const savingWordId = wordId;
    setStatus("saving");
    const res = await addVocabulary(savingWordId);
    if (currentWordId.current !== savingWordId) return;

    // 409-2: 이미 단어장에 있음 → 저장된 것과 같게 보여준다.
    if (!res.error || res.error.resultCode === ALREADY_IN_VOCABULARY) {
      setStatus("saved");
      // 이미 있던 단어(409-2)는 목록이 그대로라 새로 저장된 경우에만 알린다.
      if (!res.error) onSaved?.();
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

// 게스트용 저장 버튼. 모양은 같고, 누르면 로그인 안내를 펼친다.
// 대전 기록은 화면 상태에만 있고 로그인하면 메인으로 이동하므로, 로그인 링크는 새 탭으로 연다. 진행 중인 대전을 잃지 않는다.
function GuestSaveButton({ className }: { className: string }) {
  const [isHintOpen, setIsHintOpen] = useState(false);
  const rootRef = useRef<HTMLSpanElement>(null);

  // 안내가 열려 있으면 바깥을 누르거나 Esc를 눌러 닫는다. 다른 말풍선의 안내와 겹쳐 쌓이지 않게 한다.
  useEffect(() => {
    if (!isHintOpen) return;

    const closeOnOutside = (e: PointerEvent) => {
      if (!rootRef.current?.contains(e.target as Node)) setIsHintOpen(false);
    };
    const closeOnEscape = (e: KeyboardEvent) => {
      if (e.key === "Escape") setIsHintOpen(false);
    };

    document.addEventListener("pointerdown", closeOnOutside);
    document.addEventListener("keydown", closeOnEscape);
    return () => {
      document.removeEventListener("pointerdown", closeOnOutside);
      document.removeEventListener("keydown", closeOnEscape);
    };
  }, [isHintOpen]);

  return (
    // 안내는 버튼 아래에 떠서 보인다. 옆에 붙이면 말풍선 옆 좁은 자리에서 글자가 몇 자씩 줄바꿈된다.
    <span ref={rootRef} className="relative inline-flex">
      <button
        type="button"
        onClick={() => setIsHintOpen((open) => !open)}
        aria-expanded={isHintOpen}
        className={`inline-flex items-center gap-1 rounded border px-2 py-0.5 text-xs whitespace-nowrap hover:bg-gray-100 ${className}`}
      >
        <FloppyDiskIcon />
        저장
      </button>
      {isHintOpen && (
        <span
          role="status"
          className="absolute right-0 top-full z-10 mt-1 w-max max-w-64 rounded border bg-white px-2 py-1 text-xs text-gray-600 shadow"
        >
          단어장은 회원 전용이에요.{" "}
          <Link
            href="/members/login"
            target="_blank"
            rel="noopener noreferrer"
            className="underline"
          >
            로그인(새 탭)
          </Link>
          하면 저장할 수 있어요.
        </span>
      )}
    </span>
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
