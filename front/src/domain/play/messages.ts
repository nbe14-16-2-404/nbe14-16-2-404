// 방 서버와 주고받는 웹소켓 메시지. 백엔드의 play/room/에 있는 Room, RoomMessages, TickChanges, ListenedKeys, ScriptLog가 만드는 것과 같은 모양이다.

export type Vec3 = [number, number, number];

export type Part = {
  id: string;
  position: Vec3;
  size: Vec3;
  color: string;
  /** 없으면 상자 */
  shape?: string;
  transparency?: number;
  /** 2D에서 그리는 순서. 서버가 옛 버전이면 없다 */
  layer?: number;
  canCollide?: boolean;
  text?: string;
};

export type RoomPlayer = {
  id: string;
  name: string;
  color: string;
  /** 0(보임)~1(안 보임). 백엔드가 아직 옛 버전이면 없다 */
  transparency?: number;
  /** 캐릭터의 크기(배). 백엔드가 아직 옛 버전이면 없다 */
  scale?: number;
  p: Vec3;
};

/** 움직이는 발판 위에 서 있을 때, 그 발판과 발판의 중심에서 본 캐릭터의 자리 */
export type Riding = { id: string; o: Vec3 };

export type StatRow = {
  id: string;
  name: string;
  stats: Record<string, string | number | boolean | null>;
};

/** 스크립트가 받는 키와 그 설명 */
export type KeyLabel = { key: string; label: string };

export type InitMessage = {
  t: "init";
  /** 내 플레이어 id */
  you: string;
  /** 순간이동 번호. 서버는 이 번호가 다른 위치를 버린다 */
  n: number;
  title: string;
  draft: boolean;
  dimension: "2d" | "3d";
  /** 맵의 배경색. 백엔드가 아직 옛 버전이면 없다 */
  skyColor?: string;
  /** 이 방의 스크립트가 이미 멈췄는지. 백엔드가 아직 옛 버전이면 없다 */
  scriptStopped?: boolean;
  parts: Part[];
  /** 스크립트가 클릭을 받는 블록 id */
  clickable: string[];
  /** 스크립트가 받는 키. 대문자나 숫자 한 글자 */
  keys: string[];
  /** 내 화면에 보일 설명이 있는 키만 등록한 순서대로. 백엔드가 아직 옛 버전이면 없다 */
  keyLabels?: KeyLabel[];
  players: RoomPlayer[];
};

/** 구매 확인 창에 보여 줄 상품 */
export type PurchaseOffer = {
  /** 이 방에서 플레이하는 내 회원 번호 */
  buyerId: number;
  productId: number;
  name: string;
  price: number;
};

/** 스크립트가 player.ask로 띄운 질문 */
export type Question = { id: number; text: string; choices: string[] };

export type ServerMessage =
  | InitMessage
  | {
      t: "tick";
      players: { id: string; p: Vec3; r: number; on?: Riding }[];
      parts?: Part[];
      removed?: string[];
      /** 새로 클릭을 받게 된 블록 id */
      clickable?: string[];
      /** 스크립트가 바꾼 캐릭터 색 */
      colors?: { id: string; color: string }[];
      /** 스크립트가 바꾼 캐릭터 투명도 */
      transparencies?: { id: string; transparency: number }[];
      /** 크기가 바뀐 캐릭터. 내 것도 오지만 내 화면이 먼저 알린 값이다 */
      scales?: { id: string; scale: number }[];
      /** 스크립트가 새로 받게 된 키 */
      keys?: string[];
      /** 내 화면에 보일 키 설명이 바뀌었을 때만 온다. 사람마다 다를 수 있다. 바뀐 것만이 아니라 전체다 */
      keyLabels?: KeyLabel[];
    }
  | { t: "join"; player: RoomPlayer }
  | { t: "leave"; id: string }
  | { t: "teleport"; p: Vec3; n: number }
  /** 스크립트가 내 걷는 속도나 뛰는 힘을 바꿨다 */
  | {
      t: "movement";
      walkSpeed: number;
      jumpPower: number;
      /** Space를 일찍 떼면 낮게 뛰는지. 옛 서버는 보내지 않는다 */
      variableJump?: boolean;
    }
  /** 스크립트가 내 캐릭터를 위로 튕겼다. power는 jumpPower와 같은 단위 */
  | { t: "launch"; power: number }
  /** 스크립트가 내 캐릭터의 크기를 정했다. 자리가 나면 그 크기로 바꾸고 pos의 s로 알린다 */
  | { t: "scale"; scale: number }
  /** 화면 위쪽에 계속 떠 있는 글자. 빈 문자열이면 지운다 */
  | { t: "screenText"; text: string }
  /** 화면에 띄울 질문. null이면 닫는다 */
  | { t: "question"; question: Question | null }
  | { t: "msg"; text: string }
  /** 스크립트가 무한 반복 등으로 완전히 멈췄다. 이 방에서는 다시 돌지 않는다 */
  | { t: "scriptStopped" }
  /** 스크립트가 구매 확인 창을 띄워 달라고 했다. 창을 닫으면 purchaseClosed로 알린다 */
  | ({ t: "purchase" } & PurchaseOffer)
  | { t: "stats"; rows: StatRow[] }
  /** 스크립트의 print와 오류. 테스트 플레이 방에만 온다 */
  | { t: "log"; level: string; text: string }
  | { t: "chat"; id: string; name: string; text: string };

export type ClientMessage =
  /** s는 내 캐릭터의 지금 크기 */
  | { t: "pos"; n: number; p: Vec3; r: number; s: number; on?: Riding }
  | { t: "chat"; text: string }
  /** 블록을 클릭했다 */
  | { t: "click"; id: string }
  /** 스크립트가 받는 키를 눌렀다 */
  | { t: "key"; key: string }
  /** 질문의 버튼을 눌렀다. choice는 0부터 센 순서 */
  | { t: "answer"; id: number; choice: number }
  | { t: "purchaseClosed" };
