"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  useSyncExternalStore,
} from "react";

import { getUnread, markRead as requestMarkRead } from "@/domain/dm/api";
import {
  NO_UNREAD,
  type UnreadCounts,
  addUnread,
  countsFromServer,
  fetchDecision,
  isLatestReadRequest,
  setUnread,
  shouldCountLive,
} from "@/domain/dm/unread";
import { useAuthContext } from "@/global/auth/hooks/useAuth";
import {
  useDmEvents,
  useStompConnected,
} from "@/global/realtime/StompProvider";

// 서버에서 개수를 받는 사이 개수가 바뀌면(메시지를 받음, 읽음 표시) 다시 받는다. 그 횟수의 한도.
const MAX_FETCH_TRIES = 3;

const subscribeVisibility = (onChange: () => void) => {
  document.addEventListener("visibilitychange", onChange);

  return () => document.removeEventListener("visibilitychange", onChange);
};

// 이 탭이 지금 보이는지. 다른 탭을 보고 있거나 창을 내려 두면 false다.
export function usePageVisible() {
  return useSyncExternalStore(
    subscribeVisibility,
    () => !document.hidden,
    () => true,
  );
}

const DmUnreadContext = createContext<{
  counts: UnreadCounts;
  markRead: (memberId: number, messageId: number) => Promise<boolean>;
  setReadingConversation: (memberId: number | null) => void;
}>({
  counts: NO_UNREAD,
  markRead: async () => false,
  setReadingConversation: () => {},
});

// 로그인한 동안 DM 안 읽은 개수를 들고 있다. 왼쪽 메뉴와 메시지 화면이 함께 본다.
// 개수의 기준은 서버다. 처음, STOMP가 다시 연결될 때, 탭으로 돌아올 때 서버에서 받고,
// 그 사이에는 실시간으로 받은 메시지만큼 더한다.
export function DmUnreadProvider({ children }: { children: React.ReactNode }) {
  const { isLogin, loginMember } = useAuthContext();
  const memberId = isLogin ? loginMember.id : null;
  // 어느 회원의 개수인지 함께 둔다. 다른 계정으로 바꿔 로그인했을 때 앞 회원의 개수가 보이지 않게 한다.
  const [loaded, setLoaded] = useState<{
    memberId: number;
    counts: UnreadCounts;
  } | null>(null);
  const [reloadCount, setReloadCount] = useState(0);
  // 개수를 바꿀 때마다 올린다. 서버에서 받는 사이에 바뀌었는지 알아보는 데 쓴다.
  const versionRef = useRef(0);
  // 지금 읽고 있는 대화의 상대 (열어 두었고 서버와 맞춰진 대화). 그 대화의 메시지는 대화 화면이 읽음으로
  // 표시하므로 개수에 더하지 않는다.
  const readingMemberIdRef = useRef<number | null>(null);
  // 상대별로 가장 뒤까지 읽음 표시를 요청한 메시지 id. 늦게 온 옛 응답을 가려내는 데 쓴다.
  const latestReadRequestRef = useRef(new Map<number, number>());

  useEffect(() => {
    if (memberId === null) return;

    let ignore = false;

    (async () => {
      for (let tries = 1; tries <= MAX_FETCH_TRIES; tries++) {
        const version = versionRef.current;
        const res = await getUnread();
        if (ignore) return;
        // 실패하면 지금 값을 그대로 둔다. 다시 연결되거나 탭으로 돌아올 때 다시 받는다.
        if (!res.ok) return;

        const decision = fetchDecision({
          versionAtStart: version,
          versionNow: versionRef.current,
          tries,
          maxTries: MAX_FETCH_TRIES,
        });
        if (decision === "retry") continue;

        setLoaded({ memberId, counts: countsFromServer(res.data.counts) });
        return;
      }
    })();

    return () => {
      ignore = true;
    };
  }, [memberId, reloadCount]);

  // 계정이 바뀌면 앞 회원이 요청한 읽음 표시 기록은 버린다.
  useEffect(() => () => latestReadRequestRef.current.clear(), [memberId]);

  // 끊긴 동안 온 메시지는 실시간으로 받지 못했다.
  useStompConnected(() => setReloadCount((count) => count + 1));

  // 다른 탭이나 다른 기기에서 읽었을 수 있다. 읽음 표시는 실시간으로 오지 않으므로 탭으로 돌아올 때 다시 받는다.
  useEffect(
    () =>
      subscribeVisibility(() => {
        if (!document.hidden) setReloadCount((count) => count + 1);
      }),
    [],
  );

  useDmEvents((message) => {
    const count = shouldCountLive({
      senderId: message.senderId,
      readingMemberId: readingMemberIdRef.current,
      pageVisible: !document.hidden,
    });
    if (!count) return;

    versionRef.current++;
    setLoaded((prev) =>
      prev === null
        ? prev
        : { ...prev, counts: addUnread(prev.counts, message.senderId) },
    );
  });

  const markRead = useCallback(async (otherId: number, messageId: number) => {
    const requests = latestReadRequestRef.current;
    requests.set(otherId, Math.max(requests.get(otherId) ?? 0, messageId));

    const res = await requestMarkRead(otherId, messageId);
    if (!res.ok) return false;

    // 서버에는 반영됐다. 다만 더 뒤까지 요청한 것이 있으면 이 응답의 개수는 옛 값이라 쓰지 않는다.
    if (!isLatestReadRequest(messageId, requests.get(otherId))) return true;

    versionRef.current++;
    setLoaded((prev) =>
      prev === null
        ? prev
        : {
            ...prev,
            counts: setUnread(prev.counts, otherId, res.data.unreadCount),
          },
    );

    return true;
  }, []);

  const setReadingConversation = useCallback((otherId: number | null) => {
    readingMemberIdRef.current = otherId;
  }, []);

  const counts =
    loaded !== null && loaded.memberId === memberId ? loaded.counts : NO_UNREAD;

  return (
    <DmUnreadContext.Provider
      value={{ counts, markRead, setReadingConversation }}
    >
      {children}
    </DmUnreadContext.Provider>
  );
}

// counts: 상대별 안 읽은 개수. 로그인하지 않았거나 아직 받지 못했으면 비어 있다.
// markRead: 그 상대와의 대화를 messageId까지 읽은 것으로 표시하고 개수를 맞춘다. 실패하면 false.
// setReadingConversation: 지금 읽고 있는 대화의 상대를 알린다. 대화를 열어 두었고 서버와 맞춰졌을 때만 알리고,
//   닫거나 다시 받는 중에는 null로 돌린다.
export function useDmUnread() {
  return useContext(DmUnreadContext);
}
