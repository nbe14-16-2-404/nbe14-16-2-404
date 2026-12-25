"use client";

import { useRouter, useSearchParams } from "next/navigation";

import { useEffect, useState } from "react";

import { useDmUnread } from "@/domain/dm/DmUnreadProvider";
import { dmUrl, parseMemberId } from "@/domain/dm/messages";
import { badgeText, totalUnread } from "@/domain/dm/unread";
import { getFriends } from "@/domain/friend/api";
import type { FriendDto } from "@/domain/friend/types";
import withLogin from "@/global/auth/hoc/withLogin";
import { useAuthContext } from "@/global/auth/hooks/useAuth";
import {
  usePresenceEvents,
  useStompConnected,
} from "@/global/realtime/StompProvider";

import Conversation from "./Conversation";

// 대화 목록은 친구 목록이다. DM은 친구에게만 보낼 수 있다. 서버가 한 번에 주는 최대 수만큼 받는다.
const FRIEND_PAGE_SIZE = 100;

// 메시지 화면. 대화 상대(친구) 목록을 보여 주고, 친구를 고르면 그 친구와의 대화를 보여 준다.
// 고른 친구는 주소(/dm?with=회원id)에 둔다. 친구 화면의 "메시지" 버튼이 이 주소로 보낸다.
export default withLogin(function DmPage() {
  const router = useRouter();
  const { loginMember } = useAuthContext();
  const selectedId = parseMemberId(useSearchParams().get("with"));

  const [friends, setFriends] = useState<FriendDto[] | null>(null);
  const [friendTotalPages, setFriendTotalPages] = useState(1);
  // 주소로 고른 친구가 목록 첫 쪽에 없을 때 다음 쪽들에서 찾은 결과. friend가 null이면 끝까지 찾아도 없었다.
  const [lookup, setLookup] = useState<{
    memberId: number;
    friend: FriendDto | null;
  } | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  // 다음 쪽들에서 친구를 찾다가 난 오류. 첫 쪽 조회의 오류(errorMsg)와 따로 둔다.
  // 같이 두면 "다시 시도" 때 첫 쪽 조회가 나중에 성공하면서 찾기 오류까지 지워, 찾는 중 표시에서 멈춘다.
  const [lookupErrorMsg, setLookupErrorMsg] = useState("");
  const [reloadCount, setReloadCount] = useState(0);
  // 목록을 받은 뒤 실시간으로 온 접속 상태 (회원 ID → 온라인 여부). 다시 연결되면 비우고 목록을 새로 받는다.
  const [liveOnline, setLiveOnline] = useState<ReadonlyMap<number, boolean>>(
    new Map(),
  );
  // 상대별 안 읽은 개수. 서버가 기억하므로 새로고침해도 남는다. 대화를 열면 대화 화면이 읽음으로 표시한다.
  const { counts: unreadCounts } = useDmUnread();

  useEffect(() => {
    let ignore = false;

    getFriends(1, FRIEND_PAGE_SIZE).then((res) => {
      if (ignore) return;

      if (res.error) {
        setErrorMsg(res.error.msg);
        return;
      }

      setFriends(res.data.content);
      setFriendTotalPages(res.data.pageable.totalPages);
      setErrorMsg("");
    });

    return () => {
      ignore = true;
    };
  }, [reloadCount]);

  usePresenceEvents((message) =>
    setLiveOnline((prev) =>
      new Map(prev).set(message.memberId, message.status === "ONLINE"),
    ),
  );

  useStompConnected(() => {
    setLiveOnline(new Map());
    setReloadCount((count) => count + 1);
  });

  // 대화를 보는 동안 다른 친구에게서 온 안 읽은 메시지의 수
  const otherUnreadCount = totalUnread(unreadCounts, selectedId ?? undefined);

  const hasMoreFriends = friendTotalPages > 1;
  const inFirstPage = friends?.find((f) => f.memberId === selectedId) ?? null;
  // 친구가 한 쪽(100명)을 넘으면, 고른 친구가 첫 쪽에 없을 수 있다. 그때는 다음 쪽들에서 찾아야 한다.
  const needsLookup =
    friends !== null &&
    selectedId !== null &&
    inFirstPage === null &&
    hasMoreFriends;
  const lookedUp = lookup !== null && lookup.memberId === selectedId;
  const lookingUp = needsLookup && !lookedUp;
  const selected = inFirstPage ?? (lookedUp ? lookup.friend : null);
  // 찾기 오류는 찾아야 하는 동안에만 보여 준다. 목록으로 돌아가거나 첫 쪽에 있는 친구를 열면
  // 찾기가 다시 돌지 않아 오류가 비워지지 않으므로, 그때는 가린다.
  const shownErrorMsg = errorMsg || (needsLookup ? lookupErrorMsg : "");

  useEffect(() => {
    if (!needsLookup || selectedId === null) return;

    let ignore = false;

    setLookupErrorMsg("");

    (async () => {
      for (let page = 2; page <= friendTotalPages; page++) {
        const res = await getFriends(page, FRIEND_PAGE_SIZE);
        if (ignore) return;

        // 찾다가 실패하면 "없는 회원"으로 단정하지 않고 오류를 보여 준다. 다시 시도하면 처음부터 찾는다.
        if (res.error) {
          setLookupErrorMsg(res.error.msg);
          return;
        }

        const found = res.data.content.find((f) => f.memberId === selectedId);
        if (found) {
          setLookup({ memberId: selectedId, friend: found });
          return;
        }
      }

      setLookup({ memberId: selectedId, friend: null });
    })();

    return () => {
      ignore = true;
    };
  }, [needsLookup, selectedId, friendTotalPages, reloadCount]);

  return (
    <div className="flex flex-col gap-4 p-4">
      <h1 className="text-xl font-bold">메시지</h1>

      {shownErrorMsg && (
        <div className="flex items-center gap-2">
          <p className="text-red-600">{shownErrorMsg}</p>
          <button
            type="button"
            onClick={() => setReloadCount((count) => count + 1)}
            className="shrink-0 rounded border px-2 py-1 text-sm hover:bg-gray-100"
          >
            다시 시도
          </button>
        </div>
      )}

      {!friends && !errorMsg && <p className="text-gray-500">불러오는 중</p>}

      {friends && friends.length === 0 && (
        <p className="py-10 text-center text-gray-500">
          메시지는 친구와 주고받을 수 있어요. 친구 화면에서 먼저 친구를 만들어
          보세요.
        </p>
      )}

      {/* 화면 가운데 영역이 좁아서 목록과 대화를 나란히 두지 않는다. 친구를 고르면 목록 자리에 대화가 들어온다. */}
      {friends && friends.length > 0 && selectedId === null && (
        <ul className="divide-y rounded border">
          {friends.map((friend) => {
            const online = liveOnline.get(friend.memberId) ?? friend.online;
            const unreadCount = unreadCounts.get(friend.memberId) ?? 0;

            return (
              <li key={friend.memberId}>
                <button
                  type="button"
                  onClick={() => router.replace(dmUrl(friend.memberId))}
                  className="flex w-full items-center gap-3 p-3 text-left hover:bg-gray-100"
                >
                  <img
                    src={friend.profileImgUrl}
                    width="36"
                    alt=""
                    className="aspect-[1/1] shrink-0 rounded-full object-cover"
                  />
                  <span className="min-w-0 flex-grow truncate font-bold">
                    {friend.nickname}
                  </span>
                  {unreadCount > 0 && (
                    <span
                      aria-label={`안 읽은 메시지 ${unreadCount}개`}
                      className="shrink-0 rounded-full bg-red-600 px-2 text-xs text-white"
                    >
                      {badgeText(unreadCount)}
                    </span>
                  )}
                  <span className="shrink-0 text-sm text-gray-500">
                    {online ? "온라인" : "오프라인"}
                  </span>
                </button>
              </li>
            );
          })}
          {hasMoreFriends && (
            <li className="p-3 text-xs text-gray-500">
              친구가 많아 앞의 {FRIEND_PAGE_SIZE}명만 보여요.
            </li>
          )}
        </ul>
      )}

      {friends && selectedId !== null && (
        <div className="flex h-[70vh] min-h-[320px] flex-col rounded border">
          <div className="flex items-center gap-2 border-b p-2">
            <button
              type="button"
              onClick={() => router.replace("/dm")}
              className="rounded border px-2 py-1 text-sm hover:bg-gray-100"
            >
              ← 목록
            </button>
            {/* 대화를 보는 동안 다른 친구에게서 온 메시지가 있으면 알려 준다 */}
            {otherUnreadCount > 0 && (
              <span className="rounded-full bg-red-600 px-2 text-xs text-white">
                다른 친구의 새 메시지 {badgeText(otherUnreadCount)}
              </span>
            )}
          </div>

          {lookingUp && !shownErrorMsg && (
            <p className="m-auto p-4 text-gray-500">친구를 찾는 중</p>
          )}

          {!selected && !lookingUp && (
            <p className="m-auto p-4 text-gray-500">
              친구 목록에 없는 회원이에요. 메시지는 친구와만 주고받을 수 있어요.
            </p>
          )}

          {selected && (
            <Conversation
              key={selected.memberId}
              myId={loginMember.id}
              friendId={selected.memberId}
              friendNickname={selected.nickname}
              online={liveOnline.get(selected.memberId) ?? selected.online}
            />
          )}
        </div>
      )}
    </div>
  );
});
