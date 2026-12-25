"use client";

import { useEffect, useLayoutEffect, useRef, useState } from "react";

import { useDmUnread, usePageVisible } from "@/domain/dm/DmUnreadProvider";
import { getMessages, sendMessage } from "@/domain/dm/api";
import {
  type ConversationState,
  EMPTY_CONVERSATION,
  MAX_CONTENT_LENGTH,
  applyLatestPage,
  applyLiveMessage,
  belongsTo,
  canSend,
  draftAfterSent,
  mergeMessages,
} from "@/domain/dm/messages";
import { markReadRetryDelay, readTarget } from "@/domain/dm/unread";
import {
  useDmEvents,
  useStompConnected,
} from "@/global/realtime/StompProvider";

// 보낸 시각에는 시간대가 붙어 온다. 보는 사람의 시간대로 바꿔 보여 준다.
const formatDateTime = (dateTime: string) =>
  new Date(dateTime).toLocaleString("ko-KR", {
    dateStyle: "short",
    timeStyle: "short",
  });

// 맨 아래에서 이만큼 안쪽에 있으면 "맨 아래를 보고 있다"로 친다.
const BOTTOM_GAP_PX = 40;

type Props = {
  myId: number;
  friendId: number;
  friendNickname: string;
  online: boolean;
};

// 한 친구와의 대화. 상대가 바뀌면 부모가 key를 바꿔 새로 만든다. (앞 대화의 목록과 입력이 남지 않게)
export default function Conversation({
  myId,
  friendId,
  friendNickname,
  online,
}: Props) {
  // 메시지 목록(오래된 것부터), 더 오래된 쪽의 위치, 빠짐없이 받은 곳을 함께 둔다. 셋은 같이 바뀌어야 한다.
  const [conversation, setConversation] =
    useState<ConversationState>(EMPTY_CONVERSATION);
  const { messages, nextCursor } = conversation;
  // 최근 쪽을 한 번이라도 받았는지
  const loaded = conversation.syncedId !== null;
  const [errorMsg, setErrorMsg] = useState("");
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [draft, setDraft] = useState("");
  const [sending, setSending] = useState(false);
  const [sendErrorMsg, setSendErrorMsg] = useState("");
  // "다시 시도"를 누르거나 STOMP가 다시 연결될 때마다 올려서 최근 쪽을 다시 받는다.
  const [reloadCount, setReloadCount] = useState(0);

  // 목록이 서버와 맞춰져 있고 연결이 이어지고 있는지. 처음과, 다시 연결된 뒤 최근 쪽을 반영하기 전에는 false다.
  // 그동안에는 놓친 메시지가 있을 수 있어서, 실시간으로 온 메시지를 "빠짐없이 받은 것"으로 치지 않는다.
  const caughtUpRef = useRef(false);
  // 같은 값을 화면 상태로도 둔다. 따라잡았을 때만 "읽고 있는 대화"로 알려야 해서, 바뀌면 다시 그려야 한다.
  const [caughtUp, setCaughtUp] = useState(false);
  // 읽음 표시가 연달아 실패한 횟수와, 다시 보내려고 올리는 값
  const markFailuresRef = useRef(0);
  const [markRetryCount, setMarkRetryCount] = useState(0);
  const markRetryTimerRef = useRef<ReturnType<typeof setTimeout>>(undefined);
  // 화면이 아직 있는지. 읽음 표시의 응답이 화면이 사라진 뒤에 올 수 있다.
  const mountedRef = useRef(true);

  useEffect(() => {
    mountedRef.current = true;

    return () => {
      mountedRef.current = false;
      clearTimeout(markRetryTimerRef.current);
    };
  }, []);

  const { markRead, setReadingConversation } = useDmUnread();
  const visible = usePageVisible();
  // 서버에 읽음으로 표시한 곳. 같은 곳을 다시 보내지 않으려고 기억한다.
  const markedReadIdRef = useRef(0);

  const listRef = useRef<HTMLDivElement>(null);
  // 맨 아래를 보고 있었는지. 그럴 때만 새 메시지가 오면 따라 내려간다. (위의 옛 대화를 읽는 중이면 그대로 둔다)
  const stickToBottomRef = useRef(true);
  // 이전 메시지를 위에 붙이기 직전의 목록 높이. 붙인 뒤 그만큼 내려서 보던 자리를 지킨다.
  const heightBeforeOlderRef = useRef<number | null>(null);
  useEffect(() => {
    let ignore = false;

    getMessages(friendId, null).then((res) => {
      if (ignore) return;

      if (!res.ok) {
        setErrorMsg(res.msg);
        return;
      }

      // 받는 동안 실시간 메시지가 붙었을 수 있어, 반영하는 시점의 상태에 합친다.
      setConversation((prev) => applyLatestPage(prev, res.data));
      caughtUpRef.current = true;
      setCaughtUp(true);
      setErrorMsg("");
    });

    return () => {
      ignore = true;
    };
  }, [friendId, reloadCount]);

  // 이 대화를 읽고 있다고 알린다. 그동안 이 상대에게서 온 메시지는 안 읽은 개수에 더해지지 않는다.
  // 서버와 맞춰졌을 때만 알린다. 기록을 받는 중이거나 받지 못했으면 읽음 표시를 보낼 수 없어서,
  // 그때 온 메시지는 개수에 더해져야 한다. (기록을 받으면 그 메시지까지 읽음으로 표시해 다시 뺀다)
  useEffect(() => {
    if (!caughtUp) return;

    setReadingConversation(friendId);

    return () => setReadingConversation(null);
  }, [caughtUp, friendId, setReadingConversation]);

  // 대화를 열었거나 열어 둔 채 메시지를 받으면 읽음으로 표시한다.
  // "빠짐없이 받은 곳"까지만 표시한다. 다시 연결된 직후에는 목록 끝의 메시지 앞에 아직 받지 못한 메시지가
  // 있을 수 있는데, 끝까지 표시하면 보지 못한 메시지가 읽은 것이 된다.
  // 탭이 보이지 않으면 읽은 것이 아니므로 미루고, 탭으로 돌아오면 그때 표시한다.
  // 실패하면 잠시 뒤 다시 보낸다(markRetryCount). 다시 연결돼 기록을 새로 받을 때도(reloadCount) 다시 보낸다.
  const syncedId = conversation.syncedId;
  useEffect(() => {
    const target = readTarget({
      pageVisible: visible,
      syncedId,
      markedReadId: markedReadIdRef.current,
    });
    if (target === null) return;

    const before = markedReadIdRef.current;
    markedReadIdRef.current = target;

    markRead(friendId, target).then((ok) => {
      if (ok) {
        markFailuresRef.current = 0;
        return;
      }

      // 그사이 더 뒤까지 보냈으면 그 요청이 맡는다. 되돌리지도, 다시 보내지도 않는다.
      if (markedReadIdRef.current !== target) return;

      // 다음에 다시 보낼 수 있게 되돌리고, 잠시 뒤 다시 보낸다.
      // 응답을 기다리는 사이 이 effect가 다시 돌았어도(다시 연결됨, 탭을 가렸다 돌아옴) 여기서 예약해야 한다.
      // 다시 돈 effect는 "이미 표시했다"고 보고 아무것도 보내지 않았기 때문이다. 화면이 사라졌을 때만 그만둔다.
      markedReadIdRef.current = before;
      if (!mountedRef.current) return;

      const delay = markReadRetryDelay(++markFailuresRef.current);
      if (delay === null) return;

      clearTimeout(markRetryTimerRef.current);
      markRetryTimerRef.current = setTimeout(
        () => setMarkRetryCount((count) => count + 1),
        delay,
      );
    });
  }, [visible, syncedId, friendId, markRead, markRetryCount, reloadCount]);

  // 실시간으로 온 메시지 중 이 대화의 것만 넣는다. 다른 친구의 메시지는 안 읽은 개수로 표시된다.
  useDmEvents((message) => {
    if (!belongsTo(message, myId, friendId)) return;

    const caughtUp = caughtUpRef.current;
    setConversation((prev) =>
      applyLiveMessage(prev, message, {
        caughtUp,
        fromMe: message.senderId === myId,
      }),
    );
  });

  // 끊긴 동안 온 메시지는 실시간으로 받지 못했으므로, 다시 연결되면 최근 쪽을 다시 받는다.
  useStompConnected(() => {
    caughtUpRef.current = false;
    setCaughtUp(false);
    setReloadCount((count) => count + 1);
  });

  // 목록이 바뀐 뒤 스크롤 위치를 맞춘다. 그리기 전에 해야 화면이 튀지 않는다.
  useLayoutEffect(() => {
    const list = listRef.current;
    if (!list) return;

    if (heightBeforeOlderRef.current !== null) {
      list.scrollTop += list.scrollHeight - heightBeforeOlderRef.current;
      heightBeforeOlderRef.current = null;
      return;
    }

    if (stickToBottomRef.current) list.scrollTop = list.scrollHeight;
  }, [messages]);

  const loadOlder = async () => {
    if (nextCursor === null || loadingOlder) return;

    const cursor = nextCursor;

    setLoadingOlder(true);
    const res = await getMessages(friendId, cursor);
    setLoadingOlder(false);

    if (!res.ok) {
      setErrorMsg(res.msg);
      return;
    }

    heightBeforeOlderRef.current = listRef.current?.scrollHeight ?? null;
    setConversation((prev) => {
      // 받는 사이 목록이 새로 시작됐으면(다시 연결돼 사이가 빠진 경우) 이 쪽은 버린다.
      // 예전 위치에서 받은 것이라, 붙이면 새 목록과의 사이가 빈다.
      if (prev.nextCursor !== cursor) return prev;

      return {
        ...prev,
        messages: mergeMessages(prev.messages, res.data.messages),
        nextCursor: res.data.nextCursor,
      };
    });
    setErrorMsg("");
  };

  const send = async () => {
    if (sending || !canSend(draft)) return;

    // 보내는 동안에도 입력창은 열려 있어 이어 쓸 수 있다. 무엇을 보냈는지 기억해 둔다.
    const sent = draft;

    setSending(true);
    setSendErrorMsg("");
    const res = await sendMessage(friendId, sent);
    setSending(false);

    // 실패하면 쓴 내용을 그대로 둔다. 다시 보낼 수 있어야 한다.
    if (!res.ok) {
      setSendErrorMsg(res.msg);
      return;
    }

    stickToBottomRef.current = true;
    setConversation((prev) => ({
      ...prev,
      messages: mergeMessages(prev.messages, [res.data]),
    }));
    // 보내는 동안 이어 쓴 글은 지우지 않는다.
    setDraft((current) => draftAfterSent(current, sent));
  };

  return (
    <div className="flex min-h-0 min-w-0 flex-grow flex-col">
      <h2 className="flex items-baseline gap-2 border-b p-3 font-bold">
        {friendNickname}
        <span className="text-sm font-normal text-gray-500">
          {online ? "온라인" : "오프라인"}
        </span>
      </h2>

      <div
        ref={listRef}
        onScroll={(e) => {
          const list = e.currentTarget;
          stickToBottomRef.current =
            list.scrollHeight - list.scrollTop - list.clientHeight <
            BOTTOM_GAP_PX;
        }}
        className="flex min-h-0 flex-grow flex-col gap-2 overflow-y-auto p-3"
      >
        {nextCursor !== null && (
          <button
            type="button"
            onClick={loadOlder}
            disabled={loadingOlder}
            className="self-center rounded border px-3 py-1 text-sm hover:bg-gray-100 disabled:opacity-40"
          >
            {loadingOlder ? "불러오는 중" : "이전 메시지 더 보기"}
          </button>
        )}

        {!loaded && !errorMsg && (
          <p className="m-auto text-gray-500">불러오는 중</p>
        )}

        {loaded && messages.length === 0 && (
          <p className="m-auto text-gray-500">
            아직 주고받은 메시지가 없어요. 먼저 인사해 보세요.
          </p>
        )}

        {messages.map((message) => {
          const mine = message.senderId === myId;

          return (
            <div
              key={message.id}
              className={`flex max-w-[80%] flex-col gap-0.5 ${mine ? "items-end self-end" : "items-start self-start"}`}
            >
              <p
                className={`rounded-lg px-3 py-2 break-words whitespace-pre-wrap ${mine ? "bg-gray-700 text-white" : "bg-gray-100"}`}
              >
                {message.content}
              </p>
              <span className="text-xs text-gray-500">
                {formatDateTime(message.createdAt)}
              </span>
            </div>
          );
        })}
      </div>

      {errorMsg && (
        <div className="flex items-center gap-2 border-t p-3">
          <p className="text-red-600">{errorMsg}</p>
          <button
            type="button"
            onClick={() => setReloadCount((count) => count + 1)}
            className="shrink-0 rounded border px-2 py-1 text-sm hover:bg-gray-100"
          >
            다시 시도
          </button>
        </div>
      )}

      <form
        onSubmit={(e) => {
          e.preventDefault();
          void send();
        }}
        className="flex flex-col gap-1 border-t p-3"
      >
        <div className="flex items-end gap-2">
          <textarea
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            onKeyDown={(e) => {
              // Enter로 보내고, Shift+Enter로 줄을 바꾼다. 한글을 조합하는 중의 Enter는 보내지 않는다.
              if (e.key !== "Enter" || e.shiftKey || e.nativeEvent.isComposing)
                return;

              e.preventDefault();
              void send();
            }}
            rows={2}
            maxLength={MAX_CONTENT_LENGTH}
            placeholder="메시지를 입력하세요"
            aria-label={`${friendNickname}님에게 보낼 메시지`}
            className="min-w-0 flex-grow resize-none rounded border p-2"
          />
          <button
            type="submit"
            disabled={sending || !canSend(draft)}
            className="shrink-0 rounded border border-gray-700 bg-gray-700 px-3 py-2 text-sm text-white hover:bg-gray-800 disabled:cursor-not-allowed disabled:opacity-40"
          >
            {sending ? "보내는 중" : "보내기"}
          </button>
        </div>
        <div className="flex justify-between text-xs text-gray-500">
          <span role="status" className="text-red-600">
            {sendErrorMsg}
          </span>
          <span>
            {draft.length}/{MAX_CONTENT_LENGTH}
          </span>
        </div>
      </form>
    </div>
  );
}
