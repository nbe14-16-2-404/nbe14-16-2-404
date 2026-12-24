"use client";

import { useRouter } from "next/navigation";

import { useEffect, useState } from "react";

import { dmUrl } from "@/domain/dm/messages";
import {
  acceptRequest,
  deleteFriendship,
  getFriends,
  getReceivedRequests,
  getSentRequests,
  rejectRequest,
  requestFriend,
} from "@/domain/friend/api";
import FriendSearch from "@/domain/friend/components/FriendSearch";
import MemberRow, { RowButton } from "@/domain/friend/components/MemberRow";
import type {
  ApiResult,
  FriendCandidateDto,
  FriendDto,
  FriendRequestDto,
  PageDto,
} from "@/domain/friend/types";
import { playWithFriendUrl } from "@/domain/play/api";
import Pagination from "@/domain/vocabulary/components/Pagination";
import withLogin from "@/global/auth/hoc/withLogin";
import {
  usePresenceEvents,
  useStompConnected,
} from "@/global/realtime/StompProvider";

const PAGE_SIZE = 10;

type Tab = "friends" | "received" | "sent";

const TABS: { value: Tab; label: string }[] = [
  { value: "friends", label: "친구" },
  { value: "received", label: "받은 요청" },
  { value: "sent", label: "보낸 요청" },
];

const EMPTY_MESSAGES: Record<Tab, string> = {
  friends: "아직 친구가 없어요. 닉네임으로 친구를 찾아 요청을 보내 보세요.",
  received: "받은 친구 요청이 없어요.",
  sent: "보낸 친구 요청이 없어요.",
};

// 목록 한 줄. 세 탭이 같은 모양으로 그리도록 필요한 값만 뽑아 둔다.
type Row = {
  // 친구 관계(요청 포함) ID. 수락·거절·취소·삭제에 쓴다.
  friendshipId: number;
  memberId: number;
  nickname: string;
  profileImgUrl: string;
  description?: string;
  // 친구 탭에서만 쓴다. 접속 상태 표시와 같이 하기용
  online?: boolean;
  playingTitle?: string;
  playingGameId?: number;
  playingRoomId?: string;
};

type RowPage = PageDto<Row>;

const formatDate = (dateTime: string) =>
  new Date(dateTime).toLocaleDateString("ko-KR");

const friendToRow = (friend: FriendDto): Row => ({
  friendshipId: friend.friendshipId,
  memberId: friend.memberId,
  nickname: friend.nickname,
  profileImgUrl: friend.profileImgUrl,
  online: friend.online,
  playingTitle: friend.playingGame?.gameTitle,
  playingGameId: friend.playingGame?.gameAppId,
  playingRoomId: friend.playingGame?.roomId,
});

// 친구의 접속 상태 문구. liveOnline은 목록을 받은 뒤 실시간으로 온 접속 상태다(없으면 목록의 값을 쓴다).
// 오프라인이 되면 플레이 중이던 게임도 끝난 것이므로 오프라인으로 보인다.
const friendStatus = (row: Row, liveOnline: boolean | undefined) => {
  if (!(liveOnline ?? row.online)) return "⚪ 오프라인";
  if (row.playingTitle) return `🎮 ${row.playingTitle} 플레이 중`;

  return "🟢 온라인";
};

const requestToRow = (request: FriendRequestDto): Row => ({
  friendshipId: request.requestId,
  memberId: request.memberId,
  nickname: request.nickname,
  profileImgUrl: request.profileImgUrl,
  description: `${formatDate(request.createdAt)} 요청`,
});

const mapPage = <T,>(
  res: ApiResult<PageDto<T>>,
  toRow: (item: T) => Row,
): ApiResult<RowPage> =>
  res.error
    ? { error: res.error }
    : { data: { ...res.data, content: res.data.content.map(toRow) } };

const loadRows = async (
  tab: Tab,
  page: number,
): Promise<ApiResult<RowPage>> => {
  if (tab === "friends")
    return mapPage(await getFriends(page, PAGE_SIZE), friendToRow);
  if (tab === "received")
    return mapPage(await getReceivedRequests(page, PAGE_SIZE), requestToRow);

  return mapPage(await getSentRequests(page, PAGE_SIZE), requestToRow);
};

// 친구 탭에서 친구 목록(플레이 중인 게임 포함)을 다시 받는 간격
const FRIENDS_REFRESH_MS = 15_000;

// 친구 화면. 친구 찾기(닉네임 검색), 친구 목록, 받은 요청, 보낸 요청을 한 화면에서 다룬다.
export default withLogin(function Page() {
  const router = useRouter();
  const [tab, setTab] = useState<Tab>("friends");
  const [page, setPage] = useState(1);
  // 친구 관계가 바뀔 때마다 늘린다. 목록과 검색 결과를 다시 불러오는 데 쓴다.
  const [reloadKey, setReloadKey] = useState(0);
  const [rowPage, setRowPage] = useState<RowPage | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // 받은 요청 수. 다른 탭을 보고 있어도 탭 이름 옆에 보여 준다. null이면 아직 모른다.
  const [receivedCount, setReceivedCount] = useState<number | null>(null);
  // 요청 중인 회원 ID들. 여러 줄을 연달아 눌러도 각자 잠금이 유지되도록 Set으로 둔다.
  const [busyMemberIds, setBusyMemberIds] = useState<ReadonlySet<number>>(
    new Set(),
  );
  // 목록을 받은 뒤 실시간으로 온 친구 접속 상태 (회원 ID → 온라인 여부).
  // 연결이 끊긴 동안 온 변화는 받지 못하므로, 다시 연결되면 비우고 목록을 새로 받는다. (아래 useStompConnected)
  const [liveOnline, setLiveOnline] = useState<ReadonlyMap<number, boolean>>(
    new Map(),
  );

  usePresenceEvents((message) =>
    setLiveOnline((prev) =>
      new Map(prev).set(message.memberId, message.status === "ONLINE"),
    ),
  );

  useStompConnected(() => {
    setLiveOnline(new Map());
    setReloadKey((k) => k + 1);
  });

  // 친구가 게임을 시작하거나 끝내는 것은 실시간으로 오지 않는다.
  // 그래서 친구 탭을 보는 동안 15초마다, 그리고 다른 탭에 갔다가 돌아오면 바로 친구 목록만 다시 받는다. (같이 하기 버튼용)
  // 자동으로 다시 받다가 실패하면(일시적인 서버 오류 등) 보고 있던 목록을 그대로 둔다.
  useEffect(() => {
    if (tab !== "friends") return;

    let ignore = false;

    const refresh = async () => {
      if (document.visibilityState !== "visible") return;

      const res = await loadRows("friends", page);
      if (ignore || res.error) return;

      // 그사이 친구가 빠져 쪽이 비었으면 아래 목록 불러오기와 같이 마지막 쪽으로 옮긴다.
      const lastPage = Math.max(1, res.data.pageable.totalPages);
      if (res.data.content.length === 0 && page > lastPage) {
        setPage(lastPage);
        return;
      }

      setErrorMsg("");
      setRowPage(res.data);
    };
    const timer = setInterval(refresh, FRIENDS_REFRESH_MS);
    document.addEventListener("visibilitychange", refresh);

    return () => {
      ignore = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", refresh);
    };
    // reloadKey: 삭제 등으로 목록을 다시 불러올 때, 그 전에 보낸 자동 새로고침 응답은 버린다.
  }, [tab, page, reloadKey]);

  useEffect(() => {
    let ignore = false;

    const load = async () => {
      const res = await loadRows(tab, page);
      if (ignore) return;

      if (res.error) {
        // 이전 목록이 오류 문구와 함께 남지 않도록 비운다.
        setRowPage(null);
        setErrorMsg(res.error.msg);
        return;
      }

      // 마지막 쪽의 줄이 모두 빠지면(수락·거절·삭제 등) 빈 쪽이 온다. 그때는 마지막 쪽으로 옮긴다.
      const lastPage = Math.max(1, res.data.pageable.totalPages);
      if (res.data.content.length === 0 && page > lastPage) {
        setPage(lastPage);
        return;
      }

      setErrorMsg("");
      setRowPage(res.data);
    };

    load();

    return () => {
      ignore = true;
    };
  }, [tab, page, reloadKey]);

  useEffect(() => {
    let ignore = false;

    const load = async () => {
      // 개수만 필요하므로 한 줄만 받는다.
      const res = await getReceivedRequests(1, 1);
      if (ignore || res.error) return;

      setReceivedCount(res.data.pageable.totalElements);
    };

    load();

    return () => {
      ignore = true;
    };
  }, [reloadKey]);

  const changeTab = (next: Tab) => {
    if (next === tab) return;

    // 다른 탭의 목록이 잠깐 보이지 않게 비운다.
    setRowPage(null);
    setErrorMsg("");
    setTab(next);
    setPage(1);
  };

  // 한 회원에게 요청을 보내는 동안 그 회원의 줄만 잠근다. 끝나면 성공·실패와 상관없이 목록과 검색 결과를 다시 불러온다.
  // (실패는 대개 그사이 상대가 먼저 요청·취소·수락한 경우라, 다시 불러와야 화면이 실제 상태와 맞는다)
  const run = async (
    memberId: number,
    request: () => Promise<ApiResult<unknown>>,
  ) => {
    setBusyMemberIds((prev) => new Set(prev).add(memberId));
    const res = await request();
    setBusyMemberIds((prev) => {
      const next = new Set(prev);
      next.delete(memberId);
      return next;
    });

    if (res.error) alert(res.error.msg);

    setReloadKey((k) => k + 1);
  };

  const request = (candidate: FriendCandidateDto) =>
    run(candidate.memberId, () => requestFriend(candidate.memberId));

  const accept = (target: {
    memberId: number;
    friendshipId: number | null;
  }) => {
    if (target.friendshipId === null) return;
    const friendshipId = target.friendshipId;

    return run(target.memberId, () => acceptRequest(friendshipId));
  };

  const reject = (row: Row) => {
    if (!confirm(`${row.nickname}님의 친구 요청을 거절할까요?`)) return;

    return run(row.memberId, () => rejectRequest(row.friendshipId));
  };

  const cancel = (target: {
    memberId: number;
    nickname: string;
    friendshipId: number | null;
  }) => {
    if (target.friendshipId === null) return;
    const friendshipId = target.friendshipId;

    if (!confirm(`${target.nickname}님에게 보낸 친구 요청을 취소할까요?`))
      return;

    return run(target.memberId, () => deleteFriendship(friendshipId));
  };

  const remove = (row: Row) => {
    if (!confirm(`${row.nickname}님을 친구에서 삭제할까요?`)) return;

    return run(row.memberId, () => deleteFriendship(row.friendshipId));
  };

  return (
    <div className="mx-auto flex w-full max-w-xl flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">친구</h1>

      <FriendSearch
        reloadKey={reloadKey}
        busyMemberIds={busyMemberIds}
        onRequest={request}
        onCancel={cancel}
        onAccept={accept}
      />

      <div className="flex gap-2" role="tablist">
        {TABS.map((t) => (
          <button
            key={t.value}
            type="button"
            role="tab"
            aria-selected={tab === t.value}
            onClick={() => changeTab(t.value)}
            className={`rounded-full border px-3 py-1 text-sm ${
              tab === t.value
                ? "border-gray-800 bg-gray-800 text-white"
                : "hover:bg-gray-100"
            }`}
          >
            {t.label}
            {t.value === "received" && !!receivedCount && ` ${receivedCount}`}
          </button>
        ))}
      </div>

      {errorMsg && <p className="text-red-600">{errorMsg}</p>}

      {!rowPage && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {rowPage && rowPage.content.length === 0 && (
        <p className="py-10 text-center text-gray-500">{EMPTY_MESSAGES[tab]}</p>
      )}

      {rowPage && rowPage.content.length > 0 && (
        <ul className="divide-y rounded border">
          {rowPage.content.map((row) => {
            const disabled = busyMemberIds.has(row.memberId);

            return (
              <MemberRow
                key={row.friendshipId}
                nickname={row.nickname}
                profileImgUrl={row.profileImgUrl}
                description={
                  tab === "friends"
                    ? friendStatus(row, liveOnline.get(row.memberId))
                    : row.description
                }
              >
                {tab === "friends" &&
                  // 같이 하기: 친구가 공개 방에서 플레이 중이고 온라인일 때만 (온라인 기준은 friendStatus와 같다)
                  row.playingGameId !== undefined &&
                  row.playingRoomId !== undefined &&
                  (liveOnline.get(row.memberId) ?? row.online) && (
                    <RowButton
                      primary
                      onClick={() =>
                        router.push(
                          playWithFriendUrl(
                            row.playingGameId!,
                            row.playingRoomId!,
                          ),
                        )
                      }
                    >
                      같이 하기
                    </RowButton>
                  )}
                {tab === "friends" && (
                  <RowButton onClick={() => router.push(dmUrl(row.memberId))}>
                    메시지
                  </RowButton>
                )}
                {tab === "friends" && (
                  <RowButton disabled={disabled} onClick={() => remove(row)}>
                    삭제
                  </RowButton>
                )}
                {tab === "received" && (
                  <>
                    <RowButton
                      primary
                      disabled={disabled}
                      onClick={() => accept(row)}
                    >
                      수락
                    </RowButton>
                    <RowButton disabled={disabled} onClick={() => reject(row)}>
                      거절
                    </RowButton>
                  </>
                )}
                {tab === "sent" && (
                  <RowButton disabled={disabled} onClick={() => cancel(row)}>
                    취소
                  </RowButton>
                )}
              </MemberRow>
            );
          })}
        </ul>
      )}

      {rowPage && (
        <Pagination
          page={page}
          totalPages={rowPage.pageable.totalPages}
          onChange={setPage}
        />
      )}
    </div>
  );
});
