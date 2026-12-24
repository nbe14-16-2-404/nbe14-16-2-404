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
  setUnread,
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
  setOpenConversation: (memberId: number | null) => void;
}>({
  counts: NO_UNREAD,
  markRead: async () => false,
  setOpenConversation: () => {},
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
  // 지금 열어 둔 대화의 상대. 그 대화의 메시지는 대화 화면이 읽음으로 표시하므로 개수에 더하지 않는다.
  const openConversationRef = useRef<number | null>(null);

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

        // 받는 사이 개수가 바뀌었으면 이 응답이 그 변화를 담았는지 알 수 없다. 다시 받는다.
        if (version !== versionRef.current && tries < MAX_FETCH_TRIES) continue;

        setLoaded({ memberId, counts: countsFromServer(res.data.counts) });
        return;
      }
    })();

    return () => {
      ignore = true;
    };
  }, [memberId, reloadCount]);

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
    // 열어 두고 보고 있는 대화의 메시지는 대화 화면이 곧 읽음으로 표시한다. 더했다 빼면 메뉴의 숫자가 깜빡인다.
    // 탭이 보이지 않으면 읽은 것이 아니므로 더한다.
    if (message.senderId === openConversationRef.current && !document.hidden)
      return;

    versionRef.current++;
    setLoaded((prev) =>
      prev === null
        ? prev
        : { ...prev, counts: addUnread(prev.counts, message.senderId) },
    );
  });

  const markRead = useCallback(async (otherId: number, messageId: number) => {
    const res = await requestMarkRead(otherId, messageId);
    if (!res.ok) return false;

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

  const setOpenConversation = useCallback((otherId: number | null) => {
    openConversationRef.current = otherId;
  }, []);

  const counts =
    loaded !== null && loaded.memberId === memberId ? loaded.counts : NO_UNREAD;

  return (
    <DmUnreadContext.Provider value={{ counts, markRead, setOpenConversation }}>
      {children}
    </DmUnreadContext.Provider>
  );
}

// counts: 상대별 안 읽은 개수. 로그인하지 않았거나 아직 받지 못했으면 비어 있다.
// markRead: 그 상대와의 대화를 messageId까지 읽은 것으로 표시하고 개수를 맞춘다. 실패하면 false.
// setOpenConversation: 지금 열어 둔 대화의 상대를 알린다. 닫을 때는 null.
export function useDmUnread() {
  return useContext(DmUnreadContext);
}
