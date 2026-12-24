"use client";

import { useEffect, useLayoutEffect, useRef, useState } from "react";

import { getMessages, sendMessage } from "@/domain/dm/api";
import {
  type DmMessage,
  MAX_CONTENT_LENGTH,
  applyLatestPage,
  belongsTo,
  canSend,
  mergeMessages,
} from "@/domain/dm/messages";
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
  // 오래된 것부터. 위에서 아래로 그대로 그린다.
  const [messages, setMessages] = useState<DmMessage[]>([]);
  // 더 오래된 메시지가 있으면 그 위치. 없으면 null
  const [nextCursor, setNextCursor] = useState<number | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [errorMsg, setErrorMsg] = useState("");
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [draft, setDraft] = useState("");
  const [sending, setSending] = useState(false);
  const [sendErrorMsg, setSendErrorMsg] = useState("");
  // "다시 시도"를 누르거나 STOMP가 다시 연결될 때마다 올려서 최근 쪽을 다시 받는다.
  const [reloadCount, setReloadCount] = useState(0);

  const listRef = useRef<HTMLDivElement>(null);
  // 맨 아래를 보고 있었는지. 그럴 때만 새 메시지가 오면 따라 내려간다. (위의 옛 대화를 읽는 중이면 그대로 둔다)
  const stickToBottomRef = useRef(true);
  // 이전 메시지를 위에 붙이기 직전의 목록 높이. 붙인 뒤 그만큼 내려서 보던 자리를 지킨다.
  const heightBeforeOlderRef = useRef<number | null>(null);
  // 최근 쪽을 받는 동안 state가 바뀔 수 있어, 반영할 때는 가장 새 값을 읽는다.
  const latestRef = useRef({ messages, nextCursor });

  useEffect(() => {
    latestRef.current = { messages, nextCursor };
  });

  useEffect(() => {
    let ignore = false;

    getMessages(friendId, null).then((res) => {
      if (ignore) return;

      if (!res.ok) {
        setErrorMsg(res.msg);
        return;
      }

      const applied = applyLatestPage(
        latestRef.current.messages,
        latestRef.current.nextCursor,
        res.data,
      );
      setMessages(applied.messages);
      setNextCursor(applied.nextCursor);
      setLoaded(true);
      setErrorMsg("");
    });

    return () => {
      ignore = true;
    };
  }, [friendId, reloadCount]);

  // 실시간으로 온 메시지 중 이 대화의 것만 넣는다. 다른 친구의 메시지는 부모가 "새 메시지"로 표시한다.
  useDmEvents((message) => {
    if (!belongsTo(message, myId, friendId)) return;

    setMessages((prev) => mergeMessages(prev, [message]));
  });

  // 끊긴 동안 온 메시지는 실시간으로 받지 못했으므로, 다시 연결되면 최근 쪽을 다시 받는다.
  useStompConnected(() => setReloadCount((count) => count + 1));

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

    setLoadingOlder(true);
    const res = await getMessages(friendId, nextCursor);
    setLoadingOlder(false);

    if (!res.ok) {
      setErrorMsg(res.msg);
      return;
    }

    heightBeforeOlderRef.current = listRef.current?.scrollHeight ?? null;
    setMessages((prev) => mergeMessages(prev, res.data.messages));
    setNextCursor(res.data.nextCursor);
    setErrorMsg("");
  };

  const send = async () => {
    if (sending || !canSend(draft)) return;

    setSending(true);
    setSendErrorMsg("");
    const res = await sendMessage(friendId, draft);
    setSending(false);

    // 실패하면 쓴 내용을 그대로 둔다. 다시 보낼 수 있어야 한다.
    if (!res.ok) {
      setSendErrorMsg(res.msg);
      return;
    }

    stickToBottomRef.current = true;
    setMessages((prev) => mergeMessages(prev, [res.data]));
    setDraft("");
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
