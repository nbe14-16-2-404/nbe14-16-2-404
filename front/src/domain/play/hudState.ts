// 게임 위에 글자로 보여 주는 것(제목, 순위표, 화면 글자, 채팅, 알림, 스크립트 콘솔)의 상태.
import type {
  KeyLabel,
  PurchaseOffer,
  Question,
  ServerMessage,
  StatRow,
} from "./messages";

const MAX_CHAT_LINES = 8;
const MAX_LOG_LINES = 200;
// 스크립트가 알림을 반복해서 보내도 게임 화면을 다 가리지 않게 최근 것만 남긴다.
const MAX_TOASTS = 5;

export type HudState = {
  phase: "connecting" | "playing" | "reconnecting" | "failed";
  /** phase가 failed일 때 보여 줄 이유 */
  failure: string;
  /** 로그인하지 않아서 실패했는지. 로그인 버튼을 보여 준다 */
  needsLogin: boolean;
  /** 공개된 게임이 아니어서 실패했는지. 다시 연결해도 들어갈 수 없다 */
  isGone: boolean;
  /** 이 방의 스크립트가 멈춰 게임이 더 진행되지 않는지 */
  isScriptStopped: boolean;
  /** 들어올 때 이미 멈춰 있었는지. 나갔다가 다시 들어와도 멈춘 방일 수 있다 */
  isStoppedOnJoin: boolean;
  title: string;
  /** 운영자가 만든 공식 게임인지 */
  official: boolean;
  dimension: "2d" | "3d";
  myId: string;
  rows: StatRow[];
  /** 스크립트가 player.screenText로 정한 글자. 없으면 빈 문자열 */
  screenText: string;
  /** 답을 기다리는 질문(player.ask). 없으면 null */
  question: Question | null;
  /** 스크립트가 설명을 적은 키 (players.onKey, players.setKeyLabel) */
  keyLabels: KeyLabel[];
  chat: { key: number; name: string; text: string }[];
  toasts: { key: number; text: string }[];
  logs: { key: number; level: string; text: string }[];
  isConsoleOpen: boolean;
  /** 구매 확인 창에 보여 줄 상품. 창이 닫혀 있으면 null */
  purchase: PurchaseOffer | null;
  /** 목록에 붙일 다음 key */
  nextKey: number;
};

export type HudAction =
  | { t: "start" }
  | { t: "game"; title: string; official: boolean }
  | { t: "reconnect" }
  | { t: "fail"; reason: string; needsLogin?: boolean; isGone?: boolean }
  | { t: "removeToast"; key: number }
  | { t: "closeConsole" }
  | { t: "closePurchase" }
  /** 질문에 답했다. 그사이 새 질문이 왔으면 새 질문은 남긴다 */
  | { t: "closeQuestion"; id: number }
  | ServerMessage;

export const initialHud: HudState = {
  phase: "connecting",
  failure: "",
  needsLogin: false,
  isGone: false,
  isScriptStopped: false,
  isStoppedOnJoin: false,
  title: "",
  official: false,
  dimension: "3d",
  myId: "",
  rows: [],
  screenText: "",
  question: null,
  keyLabels: [],
  chat: [],
  toasts: [],
  logs: [],
  isConsoleOpen: false,
  purchase: null,
  nextKey: 1,
};

export function hudReducer(state: HudState, action: HudAction): HudState {
  const key = state.nextKey;

  switch (action.t) {
    case "start":
      return initialHud;
    case "game":
      return { ...state, title: action.title, official: action.official };
    // 채팅과 스크립트 콘솔은 남긴다. 나머지는 다시 들어간 방에서 새로 받는다.
    case "reconnect":
      return {
        ...initialHud,
        phase: "reconnecting",
        title: state.title,
        official: state.official,
        chat: state.chat,
        logs: state.logs,
        isConsoleOpen: state.isConsoleOpen,
        nextKey: state.nextKey,
      };
    case "fail":
      return {
        ...state,
        phase: "failed",
        failure: action.reason,
        needsLogin: action.needsLogin ?? false,
        isGone: action.isGone ?? false,
      };
    case "removeToast":
      return {
        ...state,
        toasts: state.toasts.filter((toast) => toast.key !== action.key),
      };
    case "closeConsole":
      return { ...state, isConsoleOpen: false };
    case "purchase":
      return {
        ...state,
        purchase: {
          buyerId: action.buyerId,
          productId: action.productId,
          name: action.name,
          price: action.price,
        },
      };
    case "closePurchase":
      return { ...state, purchase: null };
    case "closeQuestion":
      return state.question?.id === action.id
        ? { ...state, question: null }
        : state;
    case "init":
      return {
        ...state,
        phase: "playing",
        title: action.title,
        dimension: action.dimension,
        myId: action.you,
        keyLabels: action.keyLabels ?? [],
        isScriptStopped: action.scriptStopped ?? false,
        isStoppedOnJoin: action.scriptStopped ?? false,
      };
    case "tick":
      return action.keyLabels
        ? { ...state, keyLabels: action.keyLabels }
        : state;
    case "stats":
      return { ...state, rows: action.rows };
    case "screenText":
      // 빈칸만 있으면 빈 상자가 보이므로 없는 것으로 본다
      return { ...state, screenText: action.text.trim() ? action.text : "" };
    case "question":
      return { ...state, question: action.question };
    case "scriptStopped":
      // 답을 받을 스크립트가 없으므로 질문도 닫는다
      return { ...state, isScriptStopped: true, question: null };
    case "msg":
      return {
        ...state,
        nextKey: key + 1,
        toasts: [...state.toasts, { key, text: action.text }].slice(
          -MAX_TOASTS,
        ),
      };
    case "chat":
      return {
        ...state,
        nextKey: key + 1,
        chat: [
          ...state.chat,
          { key, name: action.name, text: action.text },
        ].slice(-MAX_CHAT_LINES),
      };
    case "log":
      return {
        ...state,
        nextKey: key + 1,
        isConsoleOpen: true,
        logs: [
          ...state.logs,
          { key, level: action.level, text: action.text },
        ].slice(-MAX_LOG_LINES),
      };
    // 위치·블록처럼 3D 장면에만 쓰는 메시지
    default:
      return state;
  }
}
