// 회원 스크립트(server.js 와 모듈)에서 쓰는 API 설명. 코드 편집기의 자동완성과 오류 표시에만 쓴다.
// 실제 구현은 back/src/main/resources/play/script/runtime.js. 그쪽 API 를 바꾸면 여기도 함께 바꿔야 한다.
// 회원 스크립트는 타입이 없는 JS라, 아무 값이나 받는 곳은 일부러 any로 적는다.
/* eslint-disable @typescript-eslint/no-explicit-any */

// 서버를 지키려고 막아 둔 것 (넘으면 오류가 나거나 스크립트가 멈춘다)
//  - 배열 함수(fill, map, sort 등)는 100만 칸까지만 다룬다
//  - Proxy 는 쓸 수 없다
//  - 이벤트 하나에서 CPU 2초, 메모리 64MB까지만 쓸 수 있다

/** [x, y, z] */
type Vec3 = number[];

interface PartProps {
  name?: string;
  /** 보이는 모양. "Block" 상자, "Ball" 공, "Cylinder" 세워 둔 원기둥. 충돌과 닿음은 모두 상자로 판정한다 */
  shape?: "Block" | "Ball" | "Cylinder";
  /** 블록 중심 [x, y, z] */
  position?: Vec3;
  /** 가로·높이·깊이 [x, y, z]. 0.1 이상 */
  size?: Vec3;
  /** '#rrggbb' */
  color?: string;
  /** 0 = 불투명, 1 = 안 보임 */
  transparency?: number;
  /** 2D 게임에서 그리는 순서. -10~10 정수, 처음 값은 0. 클수록 앞에 보인다. 캐릭터는 0이라 음수면 늘 캐릭터 뒤, 양수면 늘 앞이다. 충돌과 닿음은 그대로고, 3D 게임에서는 쓰지 않는다 */
  layer?: number;
  /** false 면 통과할 수 있다 (닿음 이벤트는 그대로 발생) */
  canCollide?: boolean;
  /** 블록 앞뒷면에 쓰는 글자. shape 가 "Block"일 때만 보인다. 80자까지, \n 으로 줄바꿈 */
  text?: string;
}

/** 맵에 놓인 블록 */
interface Part extends Required<PartProps> {
  readonly id: string;
  readonly kind: "Part" | "Spawn";
  /** 아직 삭제되지 않았으면 true */
  readonly alive: boolean;
  /**
   * 플레이어가 이 블록에 닿으면 실행. side는 처음 닿은 이 블록의 면이다. 예: part.onTouched((player, part, side) => { if (side === 'top') part.destroy(); })
   * "top" 밟음, "bottom" 머리로 받음, "left" x가 작은 쪽, "right" x가 큰 쪽, "front" z가 큰 쪽, "back" z가 작은 쪽. 2D 게임에는 "front"와 "back"이 없다
   */
  onTouched(
    fn: (
      player: Player,
      part: Part,
      side: "top" | "bottom" | "left" | "right" | "front" | "back",
    ) => any,
  ): void;
  /** 닿아 있던 플레이어가 이 블록에서 벗어나면 실행. 순간이동하거나 게임을 나가도 실행된다. 블록을 없애면 실행되지 않는다 */
  onTouchEnded(fn: (player: Player, part: Part) => any): void;
  /** 지금 이 블록에 닿아 있는 플레이어들. 게임에 들어온 순서다. onTouched를 쓰지 않은 블록에서도 되고, 없앤 블록이면 빈 배열. 예: every(1, () => { if (plate.touchingPlayers().length >= 2) print('두 명이 모였어요'); }) */
  touchingPlayers(): Player[];
  /** 플레이어가 이 블록을 마우스로 클릭하면 실행. 너무 멀거나 다른 블록에 가려 있으면 클릭되지 않는다 */
  onClicked(fn: (player: Player, part: Part) => any): void;
  /**
   * 지금 자리에서 position까지 seconds초(600까지) 동안 같은 빠르기로 옮긴다. 예: await door.moveTo([0, 10, 0], 3)
   * 도착하면 true, 중간에 끊기면 false. 다시 moveTo를 부르거나 position을 바꾸거나 블록을 없애면 끊긴다
   */
  moveTo(position: Vec3, seconds: number): Promise<boolean>;
  /** 블록을 없앤다 */
  destroy(): void;
}

/** 게임에 들어온 플레이어 */
interface Player {
  /** 접속할 때마다 새로 정해지는 번호 */
  readonly id: string;
  /** 회원 번호. 다시 들어와도 같고 사람마다 다르다. 플레이어별로 저장할 때 쓴다. 예: datastore.set('coins:' + player.memberId, 3) */
  readonly memberId: number;
  /** 화면에 보이는 이름(닉네임, 16자까지). 다른 사람과 같을 수 있다 */
  readonly name: string;
  /** name과 같은 값 */
  readonly nickname: string;
  readonly online: boolean;
  /** 현재 위치 [x, y, z] */
  readonly position: Vec3;
  /** 되살아날 자리로 되돌린다. respawnPosition을 정하지 않았으면 시작 지점 */
  respawn(): void;
  /** 맵 밖으로 떨어지거나 respawn()을 부르면 되살아날 자리 [x, y, z](캐릭터 중심). null이면 시작 지점. 다시 들어오면 null이다 */
  respawnPosition: Vec3 | null;
  /** 원하는 위치로 순간이동 */
  teleport(position: Vec3): void;
  /** 걷는 속도. 0~50, 처음 값은 16. 0이면 걷지 못한다. 다시 들어오면 처음 값으로 돌아간다 */
  walkSpeed: number;
  /** 뛰어오르는 힘. 0~60, 처음 값은 22(높이 4쯤 뛴다). 0이면 뛰지 못한다. 다시 들어오면 처음 값으로 돌아간다 */
  jumpPower: number;
  /** true면 Space를 일찍 뗄수록 낮게 뛴다. 처음 값은 false(늘 같은 높이). 이미 뛴 점프에는 적용되지 않는다. 다시 들어오면 false로 돌아간다 */
  variableJump: boolean;
  /** 캐릭터를 위로 튕긴다. power는 0보다 크고 60 이하이며 jumpPower와 같은 단위다. 공중에서도 되고, 떨어지던 속도는 버린다. teleport와 함께 쓸 때는 teleport 뒤에 부른다. 예: player.launch(25) */
  launch(power: number): void;
  /** 캐릭터의 색 '#rrggbb'. 들어올 때 무작위로 정해지고, 다시 들어오면 새로 정해진다. 나간 플레이어면 null. 예: player.color = '#ff0000' */
  get color(): string | null;
  set color(value: string);
  /** 캐릭터의 투명도. 0(보임)~1(안 보임), 처음 값은 0. 이름표와 말풍선도 함께 바뀐다. 자기 화면에서는 1이어도 흐리게 보인다. 다시 들어오면 0이다. 나간 플레이어면 null. 예: player.transparency = 1 */
  get transparency(): number | null;
  set transparency(value: number);
  /** 캐릭터의 크기(배). 0.5~3, 처음 값은 1. 부딪히고 닿는 크기도 함께 바뀐다. 발은 그대로 있고 위로 커지며, 천장이 낮으면 자리가 날 때까지 커지지 않는다. 다시 들어오면 1이다. 나간 플레이어면 null. 예: player.scale = 1.5 */
  get scale(): number | null;
  set scale(value: number);
  /** 이 플레이어 화면 위쪽에 계속 떠 있는 글자. 100자·5줄까지, \n 으로 줄바꿈. ''로 지운다. 다시 들어오면 비어 있다 */
  screenText: string;
  /** players.onKey 로 받고 있는 키의 설명을 이 플레이어에게만 다르게 보여 준다. ''면 숨기고, null 이면 다시 모두에게 보이는 설명을 따른다. 숨겨도 키는 동작한다. 다시 들어오면 사라진다. 예: door.onTouched((player) => player.setKeyLabel('E', '문 열기')) */
  setKeyLabel(key: string, label: string | null): void;
  /** 화면에 질문과 버튼(1~6개)을 띄우고 누른 선택지를 돌려준다. 시간(초)이 지나거나, 나가거나, 새 질문으로 바뀌면 null. 시간을 적지 않으면 누를 때까지 기다린다. 예: const pick = await player.ask('난이도는?', ['쉬움', '어려움'], 10) */
  ask<T extends string | number>(
    question: string | number,
    choices: readonly T[],
    seconds?: number,
  ): Promise<T | null>;
  /** 이 플레이어 화면에만 메시지를 보여 준다 */
  message(text: any): void;
  /** 순위표에 보이는 값을 정한다. 예: player.setStat('코인', 3) */
  setStat(name: string, value: number | string): void;
  getStat(name: string): any;
  /** 이 게임의 상품을 가지고 있는지. 예전에 산 것도 true */
  owns(code: string): boolean;
  /** 플레이어의 단어장에 저장한다. 게스트이거나, 잘못된 단어이거나, 사전에 없는 단어면 ok 가 false 이고 reason 에 이유가 있다.
   * onLeave 에서는 await 뒤의 코드가 실행되지 않을 수 있으니, 여러 단어는 await 없이 한 번에 부른다 */
  saveToVocabulary(word: string): Promise<{ ok: boolean; reason?: string }>;
}

interface HttpOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  query?: Record<string, any>;
  headers?: Record<string, string>;
  /** 객체를 넣으면 JSON 으로 보낸다 */
  body?: any;
}

interface HttpResponse {
  /** HTTP 상태 코드. 예: 200 */
  readonly status: number;
  /** 상태 코드가 200~299 면 true */
  readonly ok: boolean;
  readonly headers: Record<string, string>;
  readonly text: string;
  json(): any;
}

/** 맵의 블록을 찾고 만든다 */
declare const workspace: {
  /** 이름이 같은 첫 블록. 없으면 null */
  find(name: string): Part;
  /** 이름이 같은 모든 블록 */
  findAll(name: string): Part[];
  /** 맵의 모든 블록 */
  parts(): Part[];
  /** 새 블록을 만든다 */
  create(props: PartProps): Part;
};

/** 플레이어 입장·퇴장·채팅·키 입력 */
declare const players: {
  onJoin(fn: (player: Player) => any): void;
  onLeave(fn: (player: Player) => any): void;
  onChat(fn: (player: Player, text: string) => any): void;
  /** 플레이어가 키를 누르면 실행. 누르고 있어도 한 번만 실행된다. 키는 영문자나 숫자 한 글자이고, 이동에 쓰는 W A S D 는 받을 수 없다. 같은 키로 다시 부르면 앞의 함수에 더해져 모두 실행된다. 설명(label)을 적으면 플레이 화면에 "E 문 열기"처럼 보인다(20자까지). 예: players.onKey('E', (player) => { }, '문 열기') */
  onKey(key: string, fn: (player: Player) => any, label?: string): void;
  /** onKey 로 받고 있는 키의 설명만 바꾼다. 빈 글자면 설명을 지운다. 예: players.setKeyLabel('E', '문 닫기') */
  setKeyLabel(key: string, label: string): void;
  /** 맵 밖으로 떨어지거나 respawn()으로 되살아나면 실행한다. 처음 들어올 때는 실행하지 않는다 */
  onRespawn(fn: (player: Player) => any): void;
  /** 플레이어가 상품을 샀을 때 */
  onPurchase(fn: (player: Player, code: string) => any): void;
  /** 지금 게임에 있는 모든 플레이어 */
  all(): Player[];
};

/** 게임별 저장소. 서버를 껐다 켜도 남는다 */
declare const datastore: {
  /** 저장한 값. 없으면 undefined */
  get(key: string): any;
  set(key: string, value: any): void;
  /** 저장한 값을 지운다. 없는 키여도 괜찮다 */
  remove(key: string): void;
};

/** 외부 API 호출. 게임 설정의 허용 도메인만 부를 수 있다 */
declare const http: {
  /** 예: const res = await http.fetch('https://...', { query: { q: '사과' } }) */
  fetch(url: string, options?: HttpOptions): Promise<HttpResponse>;
  /** 비밀키 자리표시자. 실제 값은 플랫폼이 요청 직전에 채운다 */
  secret(name: string): string;
  hasSecret(name: string): boolean;
};

/** 상품 판매. 게임 주인이 등록한 상품만 팔 수 있고, 플레이어는 같은 상품을 한 번만 살 수 있다 */
declare const market: {
  /** 게임 주인이 등록한 상품인지. 이미 열린 방에는 새로 등록한 상품이 보이지 않는다. 다시 발행하면 다음 입장부터 보인다 */
  hasProduct(code: string): boolean;
  /**
   * 플레이어에게 구매 확인 창을 띄운다. 사는 것은 플레이어가 직접 누른다.
   * ok 는 창을 띄웠다는 뜻이다. 샀는지는 players.onPurchase 로 안다.
   */
  prompt(player: Player, code: string): { ok: boolean; reason?: string };
};

/** 한국어 단어 게임용 기능 */
declare const korean: {
  /** 두음법칙까지 따져서 이을 수 있는지. 예: korean.canFollow('노력', '역사') 는 true */
  canFollow(last: string, first: string): boolean;
  /** 이을 수 있는 첫 글자들. 예: korean.allowedFirstChars('력') 는 ['력', '역'] */
  allowedFirstChars(last: string): string[];
  /** 초성만 뽑는다. 예: korean.chosung('사과') 는 'ㅅㄱ' */
  chosung(word: string): string;
  /**
   * 표준국어대사전에 있는 명사인지. await 로 받는다. 예: if (await korean.isNoun('사과')) { }
   * 두 글자 이상의 한글이 아니면 false. 빈 글자나 100자가 넘는 글자를 넣거나, 한도를 넘었거나 사전이 고장 나 확인하지 못하면 오류가 난다
   */
  isNoun(word: string): Promise<boolean>;
  /**
   * startsWith(한 글자)로 시작하는 사전 명사 하나를 무작위로 고른다. 고를 단어가 없으면 null.
   * 두 글자 이상의 한글만 고르고, maxLength 를 주면 그보다 긴 단어는 고르지 않는다. 이미 쓴 단어가 나올 수 있다.
   * 한도를 넘었거나 사전이 고장 나 고르지 못하면 예외가 난다. 예: await korean.randomNoun({ startsWith: '과' })
   */
  randomNoun(options: {
    startsWith: string;
    maxLength?: number;
  }): Promise<string | null>;
};

/** 모듈(이름.js)이 return 한 값을 돌려준다. 모듈은 처음 부를 때 한 번만 실행된다. 예: const shop = require('shop') */
declare function require(name: string): any;

/** 몇 초 뒤에 한 번 실행. 돌려받은 함수를 부르면 취소된다 */
declare function after(seconds: number, fn: () => any): () => void;
/** 몇 초마다 반복 실행. 돌려받은 함수를 부르면 취소된다 */
declare function every(seconds: number, fn: () => any): () => void;
/** 모든 플레이어에게 메시지 */
declare function broadcast(text: any): void;
/** 테스트 플레이 콘솔에 출력 */
declare function print(...args: any[]): void;
declare const console: {
  log(...args: any[]): void;
  warn(...args: any[]): void;
  error(...args: any[]): void;
};
