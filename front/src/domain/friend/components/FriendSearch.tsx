"use client";

import { useEffect, useState } from "react";

import { searchMembers } from "@/domain/friend/api";
import MemberRow, { RowButton } from "@/domain/friend/components/MemberRow";
import {
  type FriendCandidateDto,
  NICKNAME_KW_MAX_LENGTH,
  NICKNAME_KW_MIN_LENGTH,
  type PageDto,
} from "@/domain/friend/types";

// 검색 결과는 첫 쪽만 보여 준다. 더 많으면 검색어를 길게 쓰도록 안내한다.
const RESULT_SIZE = 20;

type Props = {
  // 친구 관계가 바뀔 때마다 늘어나는 값. 바뀌면 같은 검색어로 다시 찾아 버튼(요청·취소·수락)을 맞춘다.
  reloadKey: number;
  // 요청 중인 회원 ID들. 그 줄의 버튼을 잠근다.
  busyMemberIds: ReadonlySet<number>;
  onRequest: (candidate: FriendCandidateDto) => void;
  onCancel: (candidate: FriendCandidateDto) => void;
  onAccept: (candidate: FriendCandidateDto) => void;
};

// 친구 화면 위쪽의 "닉네임으로 친구 찾기".
// 닉네임은 겹칠 수 있어, 검색 결과에서 한 명을 골라 요청을 보낸다.
export default function FriendSearch({
  reloadKey,
  busyMemberIds,
  onRequest,
  onCancel,
  onAccept,
}: Props) {
  const [kw, setKw] = useState("");
  // 마지막으로 검색한 검색어. null이면 아직 검색하지 않은 상태
  const [searchedKw, setSearchedKw] = useState<string | null>(null);
  // 같은 검색어로 다시 검색해도 다시 불러오게, 검색할 때마다 늘린다.
  const [searchCount, setSearchCount] = useState(0);
  const [isSearching, setIsSearching] = useState(false);
  const [results, setResults] = useState<PageDto<FriendCandidateDto> | null>(
    null,
  );
  const [errorMsg, setErrorMsg] = useState("");

  const trimmedKw = kw.trim();
  const canSearch = trimmedKw.length >= NICKNAME_KW_MIN_LENGTH;

  useEffect(() => {
    if (searchedKw === null) return;

    let ignore = false;

    const load = async () => {
      const res = await searchMembers(searchedKw, RESULT_SIZE);
      if (ignore) return;

      setIsSearching(false);

      if (res.error) {
        setResults(null);
        setErrorMsg(res.error.msg);
        return;
      }

      setErrorMsg("");
      setResults(res.data);
    };

    load();

    return () => {
      ignore = true;
    };
  }, [searchedKw, searchCount, reloadKey]);

  const search = (e: React.FormEvent) => {
    e.preventDefault();
    if (!canSearch || isSearching) return;

    setIsSearching(true);
    setSearchedKw(trimmedKw);
    setSearchCount((c) => c + 1);
  };

  const clear = () => {
    setKw("");
    // 응답을 기다리는 중에 닫으면 그 응답은 버려져서 "검색 중"을 풀어 줄 곳이 없다. 여기서 직접 푼다.
    setIsSearching(false);
    setSearchedKw(null);
    setResults(null);
    setErrorMsg("");
  };

  return (
    <section className="flex flex-col gap-2">
      <form onSubmit={search} className="flex gap-2">
        <input
          type="search"
          value={kw}
          onChange={(e) => setKw(e.target.value)}
          placeholder={`닉네임으로 친구 찾기 (${NICKNAME_KW_MIN_LENGTH}자 이상)`}
          aria-label="친구로 추가할 회원의 닉네임 검색"
          maxLength={NICKNAME_KW_MAX_LENGTH}
          className="min-w-0 flex-grow rounded border px-3 py-1.5"
        />
        <button
          type="submit"
          disabled={!canSearch || isSearching}
          className="rounded border px-3 py-1.5 text-sm hover:bg-gray-100 disabled:cursor-not-allowed disabled:opacity-40"
        >
          {isSearching ? "검색 중" : "검색"}
        </button>
      </form>

      {errorMsg && <p className="text-sm text-red-600">{errorMsg}</p>}

      {results && (
        <div className="flex items-baseline justify-between text-sm text-gray-500">
          <span>
            &apos;{searchedKw}&apos; 검색 결과 {results.pageable.totalElements}
            명
          </span>
          <button type="button" onClick={clear} className="underline">
            닫기
          </button>
        </div>
      )}

      {results && results.content.length === 0 && (
        <p className="text-sm text-gray-500">
          닉네임에 &apos;{searchedKw}&apos;이(가) 들어간 회원이 없어요.
        </p>
      )}

      {results && results.content.length > 0 && (
        <ul className="divide-y rounded border">
          {results.content.map((candidate) => {
            const disabled = busyMemberIds.has(candidate.memberId);

            return (
              <MemberRow
                key={candidate.memberId}
                nickname={candidate.nickname}
                profileImgUrl={candidate.profileImgUrl}
                description={
                  candidate.relation === "REQUEST_RECEIVED"
                    ? "나에게 친구 요청을 보냈어요"
                    : undefined
                }
              >
                {candidate.relation === "NONE" && (
                  <RowButton
                    primary
                    disabled={disabled}
                    onClick={() => onRequest(candidate)}
                  >
                    친구 요청
                  </RowButton>
                )}
                {candidate.relation === "REQUEST_SENT" && (
                  <RowButton
                    disabled={disabled}
                    onClick={() => onCancel(candidate)}
                  >
                    요청 취소
                  </RowButton>
                )}
                {candidate.relation === "REQUEST_RECEIVED" && (
                  <RowButton
                    primary
                    disabled={disabled}
                    onClick={() => onAccept(candidate)}
                  >
                    수락
                  </RowButton>
                )}
                {candidate.relation === "FRIEND" && (
                  <span className="px-3 py-1 text-sm text-gray-500">친구</span>
                )}
              </MemberRow>
            );
          })}
        </ul>
      )}

      {results && results.pageable.totalElements > results.content.length && (
        <p className="text-xs text-gray-500">
          결과가 많아 앞의 {results.content.length}명만 보여 줘요. 닉네임을 더
          길게 써 보세요.
        </p>
      )}
    </section>
  );
}
