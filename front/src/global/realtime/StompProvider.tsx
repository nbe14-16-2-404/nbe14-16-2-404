"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
} from "react";

import { Client, TickerStrategy } from "@stomp/stompjs";

import { useAuthContext } from "@/global/auth/hooks/useAuth";
import type { components } from "@/global/backend/apiV1/schema";
import client from "@/global/backend/client";

// 친구의 접속 상태가 바뀌었을 때 서버가 /user/queue/presence 로 보내는 메시지
export type PresenceMessage = {
  memberId: number;
  status: "ONLINE" | "OFFLINE";
};

// 친구가 보낸 DM. 서버가 /user/queue/dm 으로 보낸다. API의 DmMessageDto와 같은 모양이다.
export type DmEventMessage = components["schemas"]["DmMessageDto"];

type PresenceListener = (message: PresenceMessage) => void;
type DmListener = (message: DmEventMessage) => void;
type ConnectListener = () => void;

// 연결이 끊기면 다시 연결하기까지 기다리는 시간. 입장권을 받지 못했을 때도 이만큼 쉬고 다시 받는다.
const RECONNECT_DELAY_MS = 5000;

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

// POST /api/v1/ws-tickets — STOMP용 입장권은 게임 없이 받는다(30초, 1회용).
// 생성된 타입은 모든 필드를 필수로 만들지만(--properties-required-by-default), 서버는 gameAppId·draft 없이도 받는다.
async function issueStompTicket(): Promise<string | null> {
  try {
    const res = await client.POST("/api/v1/ws-tickets", {
      body: {} as components["schemas"]["WsTicketReqBody"],
    });

    return res.data?.data.ticket ?? null;
  } catch {
    return null;
  }
}

// 웹소켓은 백엔드에 직접 연결한다. Vercel의 rewrites는 웹소켓을 넘겨 주지 않는다. (플레이 화면과 같은 방식)
function stompUrl(ticket: string) {
  const base = process.env.NEXT_PUBLIC_API_BASE_URL!.replace(/\/+$/, "");
  // http → ws, https → wss
  return `${base.replace(/^http/, "ws")}/ws/stomp?ticket=${encodeURIComponent(ticket)}`;
}

const StompContext = createContext<{
  addPresenceListener: (listener: PresenceListener) => () => void;
  addDmListener: (listener: DmListener) => () => void;
  addConnectListener: (listener: ConnectListener) => () => void;
}>({
  addPresenceListener: () => () => {},
  addDmListener: () => () => {},
  addConnectListener: () => () => {},
});

// 로그인한 동안 모든 화면에서 STOMP 연결을 하나 유지한다. 친구 접속 상태(온라인 표시)와 DM 수신에 쓴다.
// 이 연결이 열려 있는 동안 서버는 이 회원을 "온라인"으로 본다. 탭을 모두 닫으면 오프라인이 된다.
export function StompProvider({ children }: { children: React.ReactNode }) {
  const { isLogin, loginMember } = useAuthContext();
  // 회원이 바뀌면(로그아웃 → 다른 계정 로그인) 연결을 새로 연다
  const memberId = isLogin ? loginMember.id : null;
  const presenceListenersRef = useRef(new Set<PresenceListener>());
  const dmListenersRef = useRef(new Set<DmListener>());
  const connectListenersRef = useRef(new Set<ConnectListener>());

  useEffect(() => {
    if (memberId === null) return;

    const stomp: Client = new Client({
      reconnectDelay: RECONNECT_DELAY_MS,
      // 연결이 조용히 끊긴 것을 알아채도록 서로 10초마다 신호를 보낸다
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      // 숨겨진 탭은 브라우저가 타이머를 늦춰 신호가 밀리고, 서버가 연결을 끊는다. Web Worker로 보내면 늦춰지지 않는다.
      heartbeatStrategy: TickerStrategy.Worker,
      // 연결할 때마다(다시 연결할 때도) 새 입장권을 받는다. 입장권은 1번만 쓸 수 있다.
      // 받지 못하면(서버가 꺼져 있는 등) 잠시 쉬고 다시 받는다. 그사이 로그아웃하면 그만둔다.
      beforeConnect: async () => {
        while (stomp.active) {
          const ticket = await issueStompTicket();

          if (ticket) {
            stomp.brokerURL = stompUrl(ticket);
            return;
          }

          await sleep(RECONNECT_DELAY_MS);
        }
      },
      onConnect: () => {
        stomp.subscribe("/user/queue/presence", (frame) => {
          const message = JSON.parse(frame.body) as PresenceMessage;
          presenceListenersRef.current.forEach((listener) => listener(message));
        });
        stomp.subscribe("/user/queue/dm", (frame) => {
          const message = JSON.parse(frame.body) as DmEventMessage;
          dmListenersRef.current.forEach((listener) => listener(message));
        });
        // 구독한 뒤에 알린다. 화면이 이때 목록을 다시 받으면, 끊긴 동안 놓친 변화와 목록 조회~구독 사이의 변화가 모두 반영된다
        connectListenersRef.current.forEach((listener) => listener());
      },
    });

    stomp.activate();

    return () => {
      void stomp.deactivate();
    };
  }, [memberId]);

  const addPresenceListener = useCallback((listener: PresenceListener) => {
    const listeners = presenceListenersRef.current;
    listeners.add(listener);

    return () => {
      listeners.delete(listener);
    };
  }, []);

  const addDmListener = useCallback((listener: DmListener) => {
    const listeners = dmListenersRef.current;
    listeners.add(listener);

    return () => {
      listeners.delete(listener);
    };
  }, []);

  const addConnectListener = useCallback((listener: ConnectListener) => {
    const listeners = connectListenersRef.current;
    listeners.add(listener);

    return () => {
      listeners.delete(listener);
    };
  }, []);

  return (
    <StompContext.Provider
      value={{ addPresenceListener, addDmListener, addConnectListener }}
    >
      {children}
    </StompContext.Provider>
  );
}

// 친구의 접속 상태가 바뀔 때마다 listener를 부른다. 화면이 사라지면 저절로 그만 듣는다.
export function usePresenceEvents(listener: PresenceListener) {
  const { addPresenceListener } = useContext(StompContext);
  // 화면이 다시 그려질 때마다 listener가 새로 만들어져도 구독을 다시 하지 않도록 최신 것만 기억해 둔다
  const listenerRef = useRef(listener);

  useEffect(() => {
    listenerRef.current = listener;
  });

  useEffect(
    () => addPresenceListener((message) => listenerRef.current(message)),
    [addPresenceListener],
  );
}

// DM을 받을 때마다 listener를 부른다. 내게 온 메시지만 온다. (내가 보낸 메시지는 오지 않는다)
export function useDmEvents(listener: DmListener) {
  const { addDmListener } = useContext(StompContext);
  const listenerRef = useRef(listener);

  useEffect(() => {
    listenerRef.current = listener;
  });

  useEffect(
    () => addDmListener((message) => listenerRef.current(message)),
    [addDmListener],
  );
}

// STOMP가 연결될 때마다(다시 연결될 때도) listener를 부른다. 끊긴 동안 놓친 변화를 다시 불러올 때 쓴다.
export function useStompConnected(listener: ConnectListener) {
  const { addConnectListener } = useContext(StompContext);
  const listenerRef = useRef(listener);

  useEffect(() => {
    listenerRef.current = listener;
  });

  useEffect(
    () => addConnectListener(() => listenerRef.current()),
    [addConnectListener],
  );
}
