// 회원 스크립트보다 먼저 실행되는 "플랫폼 런타임".
//
// 하는 일
//  1. 회원이 쓰는 API(workspace, players, after, every, datastore, http, korean, market, require, broadcast, print)를 전역에 만든다.
//  2. Java 쪽 host(HostApi)는 이 함수의 클로저 안에만 두어서 회원 코드가 직접 못 만지게 한다.
//  3. 마지막에 { dispatch, defineModule, apiNames } 를 돌려준다. Java(Room)는 게임 중 일이 생기면 dispatch(type, json) 를 부르고,
//     defineModule(이름, 함수) 는 server.js 를 실행하기 전에 모듈을 등록할 때만 쓴다. apiNames 는 회원 코드가 같은 이름을 선언했는지 검사할 때 쓴다.
//
// 로블록스와 비교
//  - workspace.find('Lava')        ≈ workspace:FindFirstChild("Lava")
//  - part.onTouched(fn)            ≈ part.Touched:Connect(fn) (fn 의 셋째 값 side 는 닿은 면. 로블록스에는 없어 위치를 견줘 구한다)
//  - part.onTouchEnded(fn)         ≈ part.TouchEnded:Connect(fn)
//  - part.touchingPlayers()        ≈ part:GetTouchingParts() 에서 캐릭터만 골라 Player 로 바꾼 것
//  - part.onClicked(fn)            ≈ ClickDetector 를 넣고 MouseClick:Connect(fn)
//  - await part.moveTo([x, y, z], sec) ≈ TweenService:Create(part, TweenInfo.new(sec, Linear), { Position = … }):Play() 뒤에 Completed:Wait()
//  - players.onJoin(fn)            ≈ Players.PlayerAdded:Connect(fn)
//  - after(sec, fn) / every(sec, fn) ≈ task.delay / while true do task.wait() end
//  - datastore.get / set / remove  ≈ DataStoreService:GetDataStore():GetAsync / SetAsync / RemoveAsync
//  - player.color = '#ff0000'      ≈ Player.Team 의 TeamColor (팀은 없고 색만 바꾼다)
//  - player.transparency = 1       ≈ 캐릭터 안 모든 BasePart 의 Transparency 와 Humanoid.DisplayDistanceType = None (이름표도 함께 숨긴다)
//  - player.setStat('코인', 3)     ≈ leaderstats 폴더의 IntValue
//  - player.scale = 1.5            ≈ character:ScaleTo(1.5)
//  - player.walkSpeed / jumpPower  ≈ Humanoid.WalkSpeed / JumpPower
//  - player.launch(30)             ≈ HumanoidRootPart.AssemblyLinearVelocity 의 Y 만 바꾸기
//  - player.variableJump = true    (로블록스에는 없다. LocalScript 에서 Space 를 떼면 Y 속도를 줄이는 코드를 직접 쓴다)
//  - player.screenText = '1라운드'  ≈ PlayerGui 안 ScreenGui 의 TextLabel.Text
//  - await player.ask('문제', ['O', 'X']) ≈ PlayerGui 안 TextButton 들과 RemoteFunction:InvokeClient (답은 서버가 보낸 선택지 중 하나만 받는다)
//  - players.onChat(fn)            ≈ Player.Chatted:Connect(fn)
//  - players.onKey('E', fn)        ≈ UserInputService.InputBegan (로블록스는 LocalScript 에서 받아 RemoteEvent 로 보내지만, 여기서는 서버 스크립트가 바로 받는다)
//  - player.setKeyLabel('E', '문 열기') ≈ 그 플레이어에게만 ProximityPrompt 의 ActionText 를 보여 주는 것 ('' 이면 숨기고, null 이면 모두의 설명으로)
//  - player.respawnPosition = [x, y, z] ≈ Player.RespawnLocation
//  - players.onRespawn(fn)         ≈ Player.CharacterAdded:Connect(fn) (처음 들어올 때는 부르지 않는다)
//  - part.layer = 1               ≈ GuiObject.ZIndex (2D 게임에서 블록을 그리는 순서)
//  - part.text = '사과'            ≈ SurfaceGui 안 TextLabel.Text
//  - market.prompt(player, code)  ≈ MarketplaceService:PromptGamePassPurchase (한 번 사면 계속 가진다. 사는 것은 사용자가 확인 창에서 직접)
//  - require('shop')              ≈ require(script.Parent.shop) (ModuleScript)
//  - await http.fetch(url, opts)   ≈ HttpService:RequestAsync (게임 설정에서 허용한 도메인만)
(function (host, partsJson) {
  'use strict';
  const parse = JSON.parse, toJson = JSON.stringify;

  // GraalJS 전용 내장 함수 중 필요 없는 것 제거 (파일 IO 는 샌드박스 정책으로 이미 막혀 있음)
  delete globalThis.load;
  delete globalThis.loadWithNewGlobal;

  // 배열 내장 함수는 길이만큼 돌고, 도는 동안 밖에서 멈출 수 없다. { length: 9e15 } 같은 가짜 배열로 방을 세우지 못하게 길이를 막는다.
  // Proxy 는 검사할 때와 실제로 돌 때 길이를 다르게 답할 수 있어서 없앤다.
  delete globalThis.Proxy;
  const MAX_ARRAY = 1000000;
  const { apply, getOwnPropertyDescriptor, getPrototypeOf } = Reflect;
  const isArray = Array.isArray;
  // Uint8Array 같은 타입 배열의 길이는 실제 메모리만큼이라 메모리 제한이 막는다. 바꿔치기만 못 하게 고정한다
  const typedArray = getPrototypeOf(Uint8Array.prototype);
  Object.defineProperty(typedArray, 'length', { configurable: false });
  const checkTotal = (length) => {
    if (typeof length !== 'number' || length > MAX_ARRAY) throw new RangeError('배열은 ' + MAX_ARRAY + '칸까지만 다룰 수 있습니다');
  };
  const checkLength = (target) => {
    if (target === null || (typeof target !== 'object' && typeof target !== 'function')) return;
    let owner = target;
    let d;
    while (owner && !(d = getOwnPropertyDescriptor(owner, 'length'))) owner = getPrototypeOf(owner);
    if (!d || owner === typedArray) return;
    // getter 는 읽을 때마다 다른 길이를 줄 수 있어서 거절한다
    checkTotal(d.value);
  };
  const replace = (owner, name, value) =>
    Object.defineProperty(owner, name, { value, writable: true, configurable: true, enumerable: false });
  const { flat, map, push } = Array.prototype;
  const native = { flat, map, push };
  for (const name of Object.getOwnPropertyNames(Array.prototype)) {
    // push, pop, at 등은 길이만큼 돌지 않는다
    if (['constructor', 'length', 'push', 'pop', 'at', 'keys', 'values', 'entries'].includes(name)) continue;
    const original = Array.prototype[name];
    // 자주 불리므로 보통 배열은 여기서 바로 통과시킨다
    replace(Array.prototype, name, { [name]() {
      if (!isArray(this) || this.length > MAX_ARRAY) checkLength(this);
      return apply(original, this, arguments);
    } }[name]);
  }
  // flat, flatMap 은 안쪽 배열의 길이만큼도 돈다. 안쪽 배열이 있을 때만 여기서 직접 돌아 도는 중에 멈출 수 있게 한다.
  // 원소마다 도는 코드는 실행 문장 수와 메모리를 쓰므로, 안쪽 배열이 없거나 크면 내장 함수에 맡긴다.
  const flatten = (source, depth) => {
    checkLength(source);
    const compact = apply(native.flat, source, [0]); // 빈칸만 빼고, 안쪽 배열은 풀지 않는다
    checkLength(compact);
    if (!(depth >= 1)) return compact;
    // 첫 안쪽 배열을 찾는다. some(isArray) 은 원소마다 메모리를 200바이트쯤 써서, 몸통 없는 반복문으로 문장 수도 아낀다
    const length = compact.length;
    let i = 0;
    for (let v; i < length && (typeof (v = compact[i]) !== 'object' || !isArray(v)); i++);
    if (i >= length) return compact;
    const out = [];
    append(out, compact, depth);
    return out;
  };
  const append = (out, items, depth) => {
    const length = items.length; // 도는 중에 길이가 바뀌어도 처음 길이까지만 돈다
    for (let i = 0; i < length; i++) {
      const v = items[i];
      if (depth >= 1 && isArray(v)) {
        if (v.length > 8) {
          const flat = flatten(v, depth - 1);
          checkTotal(out.length + flat.length);
          apply(native.push, out, flat);
        } else append(out, v, depth - 1);
      } else if (v !== undefined || i in items) out[out.length] = v;
    }
  };
  replace(Array.prototype, 'flat', { flat(depth = 1) { return flatten(this, Number(depth)); } }.flat);
  replace(Array.prototype, 'flatMap', { flatMap(fn, thisArg) {
    checkLength(this);
    return flatten(apply(native.map, this, [fn, thisArg]), 1);
  } }.flatMap);
  const arrayFrom = Array.from;
  replace(Array, 'from', { from(source) { checkLength(source); return apply(arrayFrom, this, arguments); } }.from);

  const describe = (e) => {
    if (e instanceof Error) {
      // 가장 안쪽부터 보면서, 플랫폼 코드가 아닌 첫 줄을 찾는다
      const frame = String(e.stack || '').split('\n')
        .map((line) => /^\s+at .*?([^\s(]+\.js):(\d+)/.exec(line))
        .find((m) => m && m[1] !== 'runtime.js');
      return e.name + ': ' + e.message + (frame ? ' (' + frame[1] + ':' + frame[2] + ')' : '');
    }
    return String(e);
  };
  // 핸들러 하나가 터져도 나머지 게임은 계속 돌게 한다. async 핸들러(Promise)의 오류도 잡는다.
  const safeCall = (fn, ...args) => {
    try {
      const r = fn(...args);
      if (r && typeof r.then === 'function') r.then(undefined, (e) => host.log('error', describe(e)));
    } catch (e) { host.log('error', describe(e)); }
  };

  // ---------- 블록(Part) ----------
  const partData = new Map();     // id -> 서버와 같은 내용의 일반 객체 (읽기용 사본)
  const partObjs = new Map();     // id -> Part 래퍼 (회원이 받는 객체)
  const touchHandlers = new Map(); // id -> [fn]
  const touchEndedHandlers = new Map(); // id -> [fn]
  const touchingIds = new Map(); // 블록 id -> 지금 닿아 있는 플레이어 id Set. 한 번도 닿지 않았으면 없다
  const clickHandlers = new Map(); // id -> [fn]
  const moving = new Map(); // moveTo 로 움직이는 블록 id -> resolve
  const MAX_MOVE_SECONDS = 600;
  const endMove = (id, arrived) => {
    const resolve = moving.get(id);
    if (!resolve) return;
    moving.delete(id);
    resolve(arrived);
  };

  const isVec = (v) => Array.isArray(v) && v.length === 3 && v.every((x) => typeof x === 'number' && isFinite(x));
  const SETTERS = {
    name: (v) => { if (typeof v !== 'string' || !v) throw new TypeError('name 은 빈 문자열이 아닌 문자열이어야 합니다'); return v.slice(0, 50); },
    shape: (v) => { if (!['Block', 'Ball', 'Cylinder'].includes(v)) throw new TypeError("shape 는 'Block', 'Ball', 'Cylinder' 중 하나여야 합니다"); return v; },
    position: (v) => { if (!isVec(v)) throw new TypeError('position 은 [x, y, z] 숫자 배열이어야 합니다'); return v.slice(); },
    size: (v) => { if (!isVec(v) || v.some((x) => x < 0.1)) throw new TypeError('size 는 0.1 이상인 [x, y, z] 숫자 배열이어야 합니다'); return v.slice(); },
    color: (v) => { if (typeof v !== 'string' || !/^#[0-9a-fA-F]{6}$/.test(v)) throw new TypeError("color 는 '#rrggbb' 형식이어야 합니다"); return v; },
    transparency: (v) => { if (typeof v !== 'number' || !(v >= 0 && v <= 1)) throw new TypeError('transparency 는 0~1 숫자여야 합니다'); return v; },
    layer: (v) => { if (!Number.isInteger(v) || v < -10 || v > 10) throw new TypeError('layer 는 -10~10 정수여야 합니다'); return v; },
    canCollide: (v) => { if (typeof v !== 'boolean') throw new TypeError('canCollide 는 true/false 여야 합니다'); return v; },
    text: (v) => { if (typeof v !== 'string') throw new TypeError('text 는 문자열이어야 합니다'); return v.slice(0, 80); },
  };

  class Part {
    constructor(id) { this.id = id; Object.freeze(this); }
    get alive() { return partData.has(this.id); }
    get kind() { return data(this).kind; }
    /** 플레이어가 이 블록에 닿으면 (player, part, side). side 는 처음 닿은 이 블록의 면 */
    onTouched(fn) {
      if (typeof fn !== 'function') throw new TypeError('onTouched 에는 함수를 넘겨야 합니다');
      data(this);
      if (!touchHandlers.has(this.id)) touchHandlers.set(this.id, []);
      touchHandlers.get(this.id).push(fn);
    }
    /** 닿아 있던 플레이어가 이 블록에서 벗어나면 (player, part). 순간이동하거나 게임을 나가도 실행된다 */
    onTouchEnded(fn) {
      if (typeof fn !== 'function') throw new TypeError('onTouchEnded 에는 함수를 넘겨야 합니다');
      data(this);
      if (!touchEndedHandlers.has(this.id)) touchEndedHandlers.set(this.id, []);
      touchEndedHandlers.get(this.id).push(fn);
    }
    /** 지금 닿아 있는 플레이어들. 순서는 players.all() 과 같다. 지운 블록이면 빈 배열 */
    touchingPlayers() {
      const ids = touchingIds.get(this.id);
      return ids && ids.size ? players.all().filter((p) => ids.has(p.id)) : [];
    }
    /** 플레이어가 이 블록을 마우스로 클릭하면 (player, part). 너무 멀리 있으면 클릭되지 않는다 */
    onClicked(fn) {
      if (typeof fn !== 'function') throw new TypeError('onClicked 에는 함수를 넘겨야 합니다');
      data(this);
      if (!clickHandlers.has(this.id)) {
        clickHandlers.set(this.id, []);
        host.setClickable(this.id);
      }
      clickHandlers.get(this.id).push(fn);
    }
    /**
     * 지금 자리에서 position 까지 seconds 초 동안 같은 빠르기로 옮긴다. await 하면 도착했을 때 true, 중간에 끊기면 false 를 받는다.
     * 다시 moveTo 를 부르거나 position 을 바꾸거나 블록을 지우면 끊긴다. 예외로 알리지 않는 이유는 saveToVocabulary 와 같다.
     */
    moveTo(position, seconds) {
      data(this);
      const to = SETTERS.position(position);
      if (typeof seconds !== 'number' || !(seconds > 0 && seconds <= MAX_MOVE_SECONDS))
        throw new TypeError('moveTo 의 시간(초)은 0보다 크고 ' + MAX_MOVE_SECONDS + ' 이하인 숫자여야 합니다');
      endMove(this.id, false);
      host.movePart(this.id, toJson(to), seconds);
      return new Promise((resolve) => moving.set(this.id, resolve));
    }
    destroy() {
      if (!partData.has(this.id)) return;
      partData.delete(this.id);
      partObjs.delete(this.id);
      touchHandlers.delete(this.id);
      touchEndedHandlers.delete(this.id);
      touchingIds.delete(this.id);
      clickHandlers.delete(this.id);
      host.destroyPart(this.id);
      endMove(this.id, false);
    }
    toString() { return 'Part(' + (partData.get(this.id) || {}).name + ')'; }
  }
  const data = (part) => {
    const d = partData.get(part.id);
    if (!d) throw new Error('이미 삭제된 블록입니다: ' + part.id);
    return d;
  };
  for (const key of Object.keys(SETTERS)) {
    Object.defineProperty(Part.prototype, key, {
      get() {
        const d = data(this);
        // 움직이는 동안에는 서버만 지금 자리를 안다
        if (key === 'position' && moving.has(this.id)) return parse(host.partPosition(this.id));
        const v = d[key];
        return Array.isArray(v) ? v.slice() : v;
      },
      set(v) {
        const d = data(this);
        const clean = SETTERS[key](v);
        d[key] = clean;
        host.setPart(this.id, key, toJson(clean));
        if (key === 'position') endMove(this.id, false);
      },
    });
  }
  const wrapPart = (id) => {
    if (!partObjs.has(id)) partObjs.set(id, new Part(id));
    return partObjs.get(id);
  };
  for (const p of parse(partsJson)) partData.set(p.id, p);

  const workspace = Object.freeze({
    /** 이름이 같은 첫 블록. 없으면 null */
    find(name) {
      for (const [id, d] of partData) if (d.name === name) return wrapPart(id);
      return null;
    },
    /** 이름이 같은 모든 블록 */
    findAll(name) {
      const out = [];
      for (const [id, d] of partData) if (d.name === name) out.push(wrapPart(id));
      return out;
    },
    parts() { return [...partData.keys()].map(wrapPart); },
    /** 새 블록 만들기. 예: workspace.create({ name: 'Coin', position: [0, 3, 0], size: [1, 1, 1], color: '#ffd32a' }) */
    create(props) {
      const init = {};
      for (const key of Object.keys(props || {})) {
        if (!SETTERS[key]) throw new TypeError('알 수 없는 속성입니다: ' + key);
        init[key] = SETTERS[key](props[key]);
      }
      const created = parse(host.createPart(toJson(init)));
      partData.set(created.id, created);
      return wrapPart(created.id);
    },
  });

  // ---------- 플레이어 ----------
  const playerObjs = new Map(); // id -> Player
  const playerStats = new Map(); // id -> { 이름: 값 }
  const pendingSaves = new Map(); // 단어장 저장 id -> resolve
  let nextSave = 1;
  const playerOwned = new Map(); // id -> 가진 상품 코드 Set
  const respawnPositions = new Map(); // id -> [x, y, z]. 정하지 않았으면 없다
  const VOID_Y = -80; // Room.VOID_Y 와 같아야 한다
  const respawnHandlers = [];
  const playerColors = new Map(); // id -> 캐릭터 색 '#rrggbb'
  const playerTransparencies = new Map(); // id -> 캐릭터 투명도 0~1
  const playerScales = new Map(); // id -> 캐릭터 크기(배)
  // Room.MIN_SCALE, MAX_SCALE 과 같아야 한다
  const MIN_SCALE = 0.5, MAX_SCALE = 3;
  const playerMoves = new Map(); // id -> { walkSpeed, jumpPower, variableJump }
  // 처음 값. 화면의 physics.js 에 있는 WALK_SPEED, JUMP_SPEED 와 같아야 한다
  const DEFAULT_MOVE = Object.freeze({ walkSpeed: 16, jumpPower: 22, variableJump: false });
  // 가장 큰 값. 가장 빠르게 걸으며 뛰어도 Room.MAX_SPEED 를 넘지 않아야 서버가 되돌리지 않는다
  const MAX_MOVE = Object.freeze({ walkSpeed: 50, jumpPower: 60 });
  const setMove = (id, key, value) => {
    if (typeof value !== 'number' || !(value >= 0 && value <= MAX_MOVE[key])) throw new TypeError(key + ' 는 0~' + MAX_MOVE[key] + ' 숫자여야 합니다');
    sendMove(id, key, value);
  };
  const sendMove = (id, key, value) => {
    const move = playerMoves.get(id);
    if (!move) return; // 이미 나간 플레이어
    move[key] = value;
    host.setMovement(id, move.walkSpeed, move.jumpPower, move.variableJump);
  };
  const playerTexts = new Map(); // id -> 화면 위쪽에 떠 있는 글자
  const asks = new Map(); // 플레이어 id -> 답을 기다리는 질문 { id, choices, resolve, cancelTimer }
  let nextAsk = 1;
  const MAX_ASK_CHOICES = 6; // Room.MAX_CHOICES 와 같아야 한다
  const MAX_ASK_SECONDS = 600;
  const REPLACED_ASK_SECONDS = 1;
  let replacedAsks = null; // 새 질문으로 바뀌어 null 을 받을 질문의 resolve 들. 줄 때를 기다리는 타이머가 없으면 null
  /**
   * 새 질문으로 바뀐 질문에 줄 null 을 예약한다. 바로 주지 않고 잠시 뒤에 준다.
   * 바로 주면 되묻는 스크립트 둘이 서로를 끝없이 끊어 방이 멈추고, 너무 빨리 주면 질문이 계속 바뀌어 누를 수 없다
   */
  const scheduleReplacedAsks = () => {
    if (replacedAsks) return;
    schedule(REPLACED_ASK_SECONDS, () => {
      const resolves = replacedAsks;
      replacedAsks = null;
      for (const resolve of resolves) resolve(null);
    }, false);
    replacedAsks = [];
  };
  const isLabel = (v) => (typeof v === 'string' && v.trim() !== '') || (typeof v === 'number' && isFinite(v));
  /** 기다리던 답을 정하고 질문을 끝낸다 */
  const endAsk = (playerId, answer) => {
    const ask = asks.get(playerId);
    if (!ask) return;
    asks.delete(playerId);
    if (ask.cancelTimer) ask.cancelTimer();
    ask.resolve(answer);
  };
  const keyHandlers = new Map(); // 키(대문자나 숫자) -> [fn]
  const joinHandlers = [], leaveHandlers = [], chatHandlers = [], purchaseHandlers = [];

  class Player {
    constructor(id, memberId, name) { this.id = id; this.memberId = memberId; this.name = name; Object.freeze(this); }
    /** name 과 같은 값 */
    get nickname() { return this.name; }
    get online() { return playerObjs.has(this.id); }
    /** 현재 위치 [x, y, z] (캐릭터 중심) */
    get position() { return parse(host.playerPosition(this.id)); }
    /** 되살아날 자리로 되돌린다. respawnPosition 을 정하지 않았으면 스폰 지점 */
    respawn() { host.respawn(this.id); }
    /** 떨어지거나 respawn() 을 부르면 되살아날 자리 [x, y, z] (캐릭터 중심). null 이면 스폰 지점 */
    get respawnPosition() { const at = respawnPositions.get(this.id); return at ? at.slice() : null; }
    set respawnPosition(position) {
      if (position !== null && !isVec(position)) throw new TypeError('respawnPosition 은 [x, y, z] 숫자 배열이나 null 이어야 합니다');
      if (position && position[1] <= VOID_Y) throw new TypeError('respawnPosition 의 높이는 ' + VOID_Y + '보다 커야 합니다. 그보다 낮으면 되살아나자마자 다시 떨어집니다');
      if (!playerObjs.has(this.id)) return; // 이미 나간 플레이어
      if (position) respawnPositions.set(this.id, position.slice());
      else respawnPositions.delete(this.id);
      host.setRespawnPosition(this.id, position && toJson(position));
    }
    /** 원하는 위치로 순간이동 [x, y, z] (캐릭터 중심 기준) */
    teleport(position) {
      if (!isVec(position)) throw new TypeError('position 은 [x, y, z] 숫자 배열이어야 합니다');
      host.teleportPlayer(this.id, toJson(position));
    }
    /** 걷는 속도(1초에 가는 거리)와 뛰어오르는 힘. 0이면 움직이지 못한다. 다시 들어오면 처음 값으로 돌아간다 */
    get walkSpeed() { return (playerMoves.get(this.id) || DEFAULT_MOVE).walkSpeed; }
    set walkSpeed(value) { setMove(this.id, 'walkSpeed', value); }
    get jumpPower() { return (playerMoves.get(this.id) || DEFAULT_MOVE).jumpPower; }
    set jumpPower(value) { setMove(this.id, 'jumpPower', value); }
    /** true 면 Space 를 일찍 뗄수록 낮게 뛴다. 처음은 false(늘 같은 높이). 다시 들어오면 false 로 돌아간다 */
    get variableJump() { return (playerMoves.get(this.id) || DEFAULT_MOVE).variableJump; }
    set variableJump(value) {
      if (typeof value !== 'boolean') throw new TypeError('variableJump 는 true 나 false 여야 합니다');
      sendMove(this.id, 'variableJump', value);
    }
    /** 캐릭터를 위로 튕긴다. power 는 jumpPower 와 같은 단위. 공중에서도 되고, 떨어지던 속도는 버린다. 예: 적을 밟았을 때 player.launch(25) */
    launch(power) {
      if (typeof power !== 'number' || !(power > 0 && power <= MAX_MOVE.jumpPower)) throw new TypeError('launch 의 힘은 0보다 크고 ' + MAX_MOVE.jumpPower + ' 이하인 숫자여야 합니다');
      if (!playerObjs.has(this.id)) return; // 이미 나간 플레이어
      host.launchPlayer(this.id, power);
    }
    /** 캐릭터의 색 '#rrggbb'. 들어올 때 무작위로 정해지고, 다시 들어오면 새로 정해진다. 나간 플레이어면 null */
    get color() { return playerColors.get(this.id) || null; }
    set color(value) {
      const color = SETTERS.color(value);
      if (!playerColors.has(this.id)) return; // 이미 나간 플레이어
      playerColors.set(this.id, color);
      host.setPlayerColor(this.id, color);
    }
    /** 캐릭터의 투명도 0(보임)~1(안 보임). 이름표와 말풍선도 함께 바뀐다. 다시 들어오면 0이다. 나간 플레이어면 null */
    get transparency() { return playerTransparencies.get(this.id) ?? null; }
    set transparency(value) {
      const transparency = SETTERS.transparency(value);
      if (!playerTransparencies.has(this.id)) return; // 이미 나간 플레이어
      playerTransparencies.set(this.id, transparency);
      host.setPlayerTransparency(this.id, transparency);
    }
    /**
     * 캐릭터의 크기(배). 0.5~3, 처음 1. 부딪히고 닿는 크기도 함께 바뀐다. 발은 그대로 있고 위로 커진다.
     * 천장이 낮으면 자리가 날 때까지 커지지 않는다. 다시 들어오면 1이다. 나간 플레이어면 null
     */
    get scale() { return playerScales.get(this.id) ?? null; }
    set scale(value) {
      if (typeof value !== 'number' || !(value >= MIN_SCALE && value <= MAX_SCALE)) throw new TypeError('scale 은 ' + MIN_SCALE + '~' + MAX_SCALE + ' 숫자여야 합니다');
      if (!playerScales.has(this.id)) return; // 이미 나간 플레이어
      playerScales.set(this.id, value);
      host.setPlayerScale(this.id, value);
    }
    /** 이 플레이어 화면 위쪽에 계속 떠 있는 글자. ''로 지운다. 너무 길면 Room 이 자르고, 자른 값을 돌려준다 */
    get screenText() { return playerTexts.get(this.id) || ''; }
    set screenText(value) {
      const text = value ?? '';
      if (typeof text !== 'string' && typeof text !== 'number') throw new TypeError('screenText 는 문자열이나 숫자여야 합니다');
      if (!playerTexts.has(this.id)) return; // 이미 나간 플레이어
      playerTexts.set(this.id, host.setScreenText(this.id, String(text)));
    }
    /** 받고 있는 키의 설명을 이 플레이어에게만 다르게 보여 준다. 빈 글자면 숨기고, null 이면 다시 모두의 설명을 따른다. 키는 그대로 동작한다 */
    setKeyLabel(key, label) {
      const name = checkListenedKey(key);
      if (label !== null) checkKeyLabel(label);
      host.setPlayerKeyLabel(this.id, name, label);
    }
    /**
     * 이 플레이어 화면에 질문과 버튼을 띄우고, 누른 선택지를 돌려준다. 예: const pick = await player.ask('난이도는?', ['쉬움', '어려움'], 10)
     * 시간(초)이 지나거나, 나가거나, 새 질문으로 바뀌면 null. 시간을 적지 않으면 누를 때까지 기다린다.
     */
    ask(question, choices, seconds) {
      if (!isLabel(question)) throw new TypeError('ask 의 질문은 빈칸이 아닌 문자열이나 숫자여야 합니다');
      if (!Array.isArray(choices) || !choices.length || choices.length > MAX_ASK_CHOICES || !choices.every(isLabel))
        throw new TypeError("ask 의 선택지는 1~" + MAX_ASK_CHOICES + "개의 문자열이나 숫자 배열이어야 합니다. 예: ['O', 'X']");
      if (seconds !== undefined && (typeof seconds !== 'number' || !(seconds > 0 && seconds <= MAX_ASK_SECONDS)))
        throw new TypeError('ask 의 시간(초)은 0보다 크고 ' + MAX_ASK_SECONDS + ' 이하인 숫자여야 합니다');
      // null 로 답하면 while (true) 로 되묻는 스크립트가 끝없이 돈다
      if (!playerObjs.has(this.id)) throw new Error('이미 나간 플레이어에게는 물을 수 없습니다: ' + this.name);
      // 타이머가 꽉 차면 schedule 이 오류를 낸다. 그때 떠 있던 질문이 그대로 남도록 예약부터 한다
      const replaced = asks.get(this.id);
      if (replaced) scheduleReplacedAsks();
      const cancelTimer = seconds && schedule(seconds, () => {
        const answer = host.closeQuestion(this.id);
        endAsk(this.id, answer < 0 ? null : asks.get(this.id).choices[answer]);
      }, false);
      const id = nextAsk++;
      const replacedAnswer = host.ask(this.id, id, String(question), toJson(choices.map(String)));
      if (replaced) {
        if (replaced.cancelTimer) replaced.cancelTimer();
        if (replacedAnswer < 0) replacedAsks.push(replaced.resolve);
        else replaced.resolve(replaced.choices[replacedAnswer]); // 바뀌기 직전에 누른 답
      }
      return new Promise((resolve) => asks.set(this.id, { id, choices: choices.slice(), resolve, cancelTimer }));
    }
    /** 이 플레이어 화면에만 메시지 */
    message(text) { host.message(this.id, String(text)); }
    /** 순위표(리더보드)에 보이는 값 */
    setStat(name, value) {
      if (typeof value !== 'number' && typeof value !== 'string') throw new TypeError('stat 값은 숫자나 문자열이어야 합니다');
      playerStats.get(this.id)[name] = value;
      host.setStat(this.id, String(name), toJson(value));
    }
    /** 이 게임의 상품을 가지고 있는지. 예전에 산 것도 true */
    owns(code) { return (playerOwned.get(this.id) || new Set()).has(code); }
    /**
     * v1 단어장에 저장한다. { ok, reason } 을 돌려준다. 게스트이거나 사전에 없는 단어면 ok 가 false.
     * 예외로 알리지 않는 이유: 게스트는 흔한데, 예외면 await 뒤의 점수 올리기 같은 코드까지 멈춘다.
     * 채팅에서 잘라 낸 단어는 비어 있거나 없을 수도 있어서(undefined), 잘못된 단어도 똑같이 결과로 알린다.
     */
    saveToVocabulary(word) {
      let clean;
      try {
        clean = checkWord(word, '단어');
      } catch (e) {
        return Promise.resolve(Object.freeze({ ok: false, reason: e.message }));
      }
      return new Promise((resolve) => {
        const id = nextSave++;
        const err = host.saveToVocabulary(id, this.id, clean);
        if (err) { resolve(Object.freeze({ ok: false, reason: err })); return; }
        pendingSaves.set(id, resolve);
      });
    }
    getStat(name) { return (playerStats.get(this.id) || {})[name]; }
    toString() { return 'Player(' + this.name + ')'; }
  }

  const checkKeyLabel = (label) => {
    if (typeof label !== 'string') throw new TypeError("키 설명은 문자열이어야 합니다. 예: '문 열기'");
  };

  const checkListenedKey = (key) => {
    const name = typeof key === 'string' ? key.toUpperCase() : '';
    if (!keyHandlers.has(name)) throw new TypeError('setKeyLabel 의 키는 먼저 onKey 로 받아야 합니다');
    return name;
  };

  const players = Object.freeze({
    onJoin(fn) { if (typeof fn !== 'function') throw new TypeError('함수를 넘겨야 합니다'); joinHandlers.push(fn); },
    onLeave(fn) { if (typeof fn !== 'function') throw new TypeError('함수를 넘겨야 합니다'); leaveHandlers.push(fn); },
    /** 플레이어가 맵 밖으로 떨어지거나 respawn() 으로 되살아나면 (player). 처음 들어올 때는 실행하지 않는다 */
    onRespawn(fn) { if (typeof fn !== 'function') throw new TypeError('함수를 넘겨야 합니다'); respawnHandlers.push(fn); },
    /** 플레이어가 채팅을 치면 (player, text) */
    onChat(fn) { if (typeof fn !== 'function') throw new TypeError('함수를 넘겨야 합니다'); chatHandlers.push(fn); },
    /** 플레이어가 키를 누르면 (player). 누르고 있어도 한 번만 실행된다. label 을 적으면 플레이 화면에 "E 문 열기"처럼 보인다 */
    onKey(key, fn, label) {
      if (typeof key !== 'string' || !/^[a-zA-Z0-9]$/.test(key)) throw new TypeError("onKey 의 키는 영문자나 숫자 한 글자여야 합니다. 예: 'E', '1'");
      if (/[wasd]/i.test(key)) throw new TypeError('W, A, S, D 는 이동에 쓰는 키라 onKey 로 받을 수 없습니다');
      if (typeof fn !== 'function') throw new TypeError('onKey 에는 함수를 넘겨야 합니다');
      if (label !== undefined) checkKeyLabel(label);
      const name = key.toUpperCase();
      if (!keyHandlers.has(name)) {
        keyHandlers.set(name, []);
        host.listenKey(name);
      }
      keyHandlers.get(name).push(fn);
      if (label !== undefined) host.setKeyLabel(name, label);
    },
    /** 받고 있는 키의 설명만 바꾼다. onKey 를 다시 부르면 함수가 하나 더 쌓여 한 번 눌러도 두 번 실행된다. 빈 글자면 설명을 지운다 */
    setKeyLabel(key, label) {
      const name = checkListenedKey(key);
      checkKeyLabel(label);
      host.setKeyLabel(name, label);
    },
    /** 플레이어가 상품을 사면 (player, code). 이때 player.owns(code) 는 이미 true 다 */
    onPurchase(fn) { if (typeof fn !== 'function') throw new TypeError('함수를 넘겨야 합니다'); purchaseHandlers.push(fn); },
    all() { return [...playerObjs.values()]; },
  });

  // ---------- 상품 판매 ----------
  // 스크립트는 "확인 창을 띄워 달라"고만 할 수 있다. 사용자 몰래 코인을 쓰지 못하게, 결제하는 API 는 아예 만들지 않는다.
  // 창으로 화면을 도배하지 못하게 하는 시간 제한은 Java(Room)에 있다. 여기 두면 스크립트가 Date.now 를 바꿔 피할 수 있다.
  const market = Object.freeze({
    /** 게임 주인이 등록한 상품인지. 상품을 등록하기 전에도 게임이 돌아가게 할 때 쓴다 */
    hasProduct(code) { return typeof code === 'string' && host.hasProduct(code); },
    /** 구매 확인 창을 띄운다. { ok, reason } 을 돌려준다. ok 는 "창을 띄웠다"는 뜻이지 "샀다"가 아니다 */
    prompt(player, code) {
      if (!(player instanceof Player)) throw new TypeError('market.prompt 의 첫 번째 값은 플레이어여야 합니다');
      if (typeof code !== 'string' || !host.hasProduct(code)) throw new Error('이 게임에 등록되지 않은 상품입니다: ' + code);
      const fail = (reason) => Object.freeze({ ok: false, reason });
      if (!player.online) return fail('이미 나간 플레이어입니다');
      if (player.owns(code)) return fail('이미 가진 상품입니다');
      const err = host.promptPurchase(player.id, code);
      if (err) return fail(err);
      return Object.freeze({ ok: true });
    },
  });

  // ---------- 타이머 ----------
  const timers = new Map(); // id -> { fn, repeat }
  let nextTimer = 1;
  const schedule = (sec, fn, repeat) => {
    if (typeof sec !== 'number' || !(sec >= 0)) throw new TypeError('시간(초)은 0 이상 숫자여야 합니다');
    if (typeof fn !== 'function') throw new TypeError('함수를 넘겨야 합니다');
    if (timers.size >= 500) throw new Error('타이머는 동시에 500개까지입니다');
    const id = nextTimer++;
    timers.set(id, { fn, repeat });
    host.setTimer(id, Math.max(repeat ? 50 : 0, sec * 1000), repeat);
    return function cancel() { if (timers.delete(id)) host.clearTimer(id); };
  };

  // ---------- 저장소 ----------
  const datastore = Object.freeze({
    get(key) {
      const v = host.storeGet(String(key));
      return v === null || v === undefined ? undefined : parse(v);
    },
    set(key, value) {
      const json = toJson(value);
      if (json === undefined) throw new TypeError('JSON 으로 바꿀 수 있는 값만 저장할 수 있습니다');
      const err = host.storeSet(String(key), json);
      if (err) throw new Error(err);
    },
    remove(key) {
      host.storeRemove(String(key));
    },
  });

  // ---------- 외부 HTTP ----------
  // 실제 요청은 Java(HttpGateway)가 다른 스레드에서 보내고, 응답은 나중에 'fetch' 이벤트로 돌아온다.
  // 그동안 게임은 계속 돈다. 회원은 await 만 쓰면 된다.
  const pendingFetches = new Map(); // id -> { resolve, reject }
  let nextFetch = 1;
  const http = Object.freeze({
    fetch(url, options) {
      return new Promise((resolve, reject) => {
        const id = nextFetch++;
        const err = host.fetch(id, String(url), toJson(options === undefined ? {} : options));
        if (err) { reject(new Error(err)); return; }
        pendingFetches.set(id, { resolve, reject });
      });
    },
    /** 비밀키 자리표시자. 실제 값은 스크립트에 절대 들어오지 않고, 플랫폼이 요청 직전에 채운다 */
    secret(name) {
      if (!host.hasSecret(String(name))) throw new Error('게임 설정에 등록되지 않은 비밀키입니다: ' + name);
      return '{{secret:' + name + '}}';
    },
    hasSecret(name) { return host.hasSecret(String(name)); },
  });

  // ---------- 한국어 ----------
  // 계산은 Java 의 DueumRule(v1 끝말잇기와 같은 코드)과 Chosung 이 한다.
  // 글자 수를 막는 이유: Java 쪽 계산은 실행 문장 수 제한에 안 걸려서, 아주 긴 문자열을 넘기면 방이 멈출 수 있다.
  const MAX_WORD = 100;
  const checkWord = (v, what) => {
    if (typeof v !== 'string' || !v) throw new TypeError(what + ' 은(는) 빈 문자열이 아닌 문자열이어야 합니다');
    if (v.length > MAX_WORD) throw new TypeError(what + ' 은(는) ' + MAX_WORD + '자까지입니다');
    return v;
  };
  // 사전 확인과 단어 고르기는 다른 스레드에서 하고 결과는 나중에 'noun', 'randomNoun' 이벤트로 온다. (http.fetch 와 같은 방식)
  const pendingNounChecks = new Map(); // id -> { resolve, reject }
  let nextNounCheck = 1;
  const korean = Object.freeze({
    /** 앞 단어(또는 끝 글자) 뒤에 이을 수 있는 첫 글자들. '력' → ['력', '역'] */
    allowedFirstChars(last) {
      const chars = [...checkWord(last, '글자')]; // 이모지처럼 두 칸을 쓰는 글자를 쪼개지 않는다
      const ch = chars[chars.length - 1];
      return ch.length === 1 ? [...host.allowedFirstChars(ch)] : [ch];
    },
    /** 두음법칙까지 따져서 이을 수 있는지. 글자끼리도('력', '역'), 단어끼리도('노력', '역사') 된다 */
    canFollow(last, first) {
      const [ch] = checkWord(first, '글자');
      return korean.allowedFirstChars(last).includes(ch);
    },
    /** 초성만 뽑는다. '사과' → 'ㅅㄱ' */
    chosung(word) { return host.chosung(checkWord(word, '단어')); },
    /**
     * 표준국어대사전에 있는 명사인지. await 하면 true / false 를 받는다. 두 글자 이상의 한글이 아니면 false.
     * 한도를 넘었거나 사전이 고장 나 확인하지 못하면 예외를 던진다.
     * 결과로 false 를 주지 않는 이유: 사전이 잠깐 안 될 때 끝말잇기가 멀쩡한 단어를 틀렸다고 처리하면 안 된다.
     */
    isNoun(word) {
      let clean;
      try {
        clean = checkWord(word, '단어');
      } catch (e) {
        return Promise.reject(e);
      }
      return new Promise((resolve, reject) => {
        const id = nextNounCheck++;
        const err = host.checkNoun(id, clean);
        if (err) { reject(new Error(err)); return; }
        pendingNounChecks.set(id, { resolve, reject });
      });
    },
    /**
     * startsWith 로 시작하는 표준국어대사전 명사 하나를 무작위로 고른다. await 하면 단어를, 고를 단어가 없으면 null 을 받는다.
     * v1 끝말잇기 봇처럼 두 글자 이상의 한글만 고르고, maxLength 를 주면 그보다 긴 단어는 고르지 않는다.
     * 이미 쓴 단어가 나올 수 있으니 스크립트에서 거른다. 한도를 넘었거나 사전이 고장 나 고르지 못하면 예외를 던진다.
     */
    randomNoun(options) {
      let first, max;
      try {
        if (options === null || typeof options !== 'object') throw new TypeError('randomNoun 에는 { startsWith, maxLength } 를 넘겨야 합니다');
        const chars = [...checkWord(options.startsWith, 'startsWith')];
        if (chars.length !== 1) throw new TypeError('startsWith 는 한 글자여야 합니다');
        first = chars[0];
        if (options.maxLength === undefined) max = MAX_WORD;
        else if (Number.isInteger(options.maxLength) && options.maxLength >= 2 && options.maxLength <= MAX_WORD) max = options.maxLength;
        else throw new TypeError('maxLength 는 2~' + MAX_WORD + ' 사이의 정수여야 합니다');
      } catch (e) {
        return Promise.reject(e);
      }
      // 한글 음절로 시작하는 명사만 고르므로, 다른 글자는 사전을 부르지 않고 바로 null
      if (!/^[가-힣]$/.test(first)) return Promise.resolve(null);
      return new Promise((resolve, reject) => {
        const id = nextNounCheck++;
        const err = host.randomNoun(id, first, max);
        if (err) { reject(new Error(err)); return; }
        pendingNounChecks.set(id, { resolve, reject });
      });
    },
  });

  // ---------- 모듈 ----------
  const modules = new Map(); // 이름 -> { run, state, value }
  const loading = []; // 지금 불러오는 중인 모듈 이름. 서로 물고 물리는지 알아낸다
  /** 모듈을 처음 부를 때 한 번만 실행하고, return 한 값을 돌려준다. 'shop', './shop', 'shop.js' 모두 된다 */
  const require = (name) => {
    if (typeof name !== 'string') throw new TypeError('require 에는 모듈 이름을 문자열로 넘겨야 합니다');
    const key = name.replace(/^\.\//, '').replace(/\.js$/, '').normalize('NFC');
    const module = modules.get(key);
    if (!module) throw new Error('없는 모듈입니다: ' + name);
    if (module.state === 'done') return module.value;
    if (module.state === 'loading')
      throw new Error('모듈이 서로를 불러오고 있습니다: ' + [...loading.slice(loading.indexOf(key)), key].join(' → '));
    // 다시 실행하면 이벤트 핸들러가 두 번 등록될 수 있다
    if (module.state === 'failed') throw new Error('오류가 난 모듈입니다: ' + name);
    module.state = 'loading';
    loading.push(key);
    try {
      const { run } = module; // module.run() 으로 부르면 모듈 안에서 this 로 이 기록을 고칠 수 있다
      module.value = run();
      module.state = 'done';
    } catch (e) {
      // Node.js 방식(module.exports = ...)으로 쓴 경우
      if (e instanceof ReferenceError && /^(module|exports) is not defined$/.test(e.message))
        e.message += '. 다른 파일에서 쓸 값은 return 으로 돌려주세요';
      throw e;
    } finally {
      loading.pop();
      if (module.state !== 'done') module.state = 'failed';
    }
    return module.value;
  };
  const defineModule = (name, run) => { modules.set(name, { run, state: 'new', value: undefined }); };

  // ---------- 전역에 공개 ----------
  const api = {
    workspace,
    players,
    datastore,
    http,
    korean,
    market,
    require,
    after: (sec, fn) => schedule(sec, fn, false),
    every: (sec, fn) => schedule(sec, fn, true),
    broadcast: (text) => host.broadcast(String(text)),
    print: (...args) => host.log('info', args.map((a) => (typeof a === 'object' ? toJson(a) : String(a))).join(' ')),
  };
  for (const [name, value] of Object.entries(api)) {
    Object.defineProperty(globalThis, name, { value, writable: false, configurable: false });
  }
  globalThis.console = Object.freeze({ log: api.print, warn: api.print, error: api.print });

  // ---------- Java(Room) -> 스크립트 이벤트 ----------
  const dispatch = (type, json) => {
    const e = parse(json);
    switch (type) {
      case 'join': {
        const p = new Player(e.id, e.memberId, e.name);
        playerObjs.set(e.id, p);
        playerStats.set(e.id, {});
        playerMoves.set(e.id, { ...DEFAULT_MOVE });
        playerTexts.set(e.id, '');
        playerColors.set(e.id, e.color);
        playerTransparencies.set(e.id, 0);
        playerScales.set(e.id, 1);
        playerOwned.set(e.id, new Set(e.owned || []));
        for (const fn of joinHandlers.slice()) safeCall(fn, p);
        break;
      }
      case 'leave': {
        const p = playerObjs.get(e.id);
        if (!p) break;
        for (const fn of leaveHandlers.slice()) safeCall(fn, p);
        playerObjs.delete(e.id);
        playerStats.delete(e.id);
        playerMoves.delete(e.id);
        playerTexts.delete(e.id);
        playerColors.delete(e.id);
        playerTransparencies.delete(e.id);
        playerScales.delete(e.id);
        playerOwned.delete(e.id);
        respawnPositions.delete(e.id);
        endAsk(e.id, null);
        break;
      }
      case 'touch':
      case 'touchEnded':
      case 'click': {
        const p = playerObjs.get(e.playerId);
        // 핸들러가 없는 블록도 기록한다. 핸들러보다 먼저 고쳐야 onTouched 안에서는 들어 있고 onTouchEnded 안에서는 빠져 있다
        if (type === 'touch' && p && partData.has(e.partId)) {
          if (!touchingIds.has(e.partId)) touchingIds.set(e.partId, new Set());
          touchingIds.get(e.partId).add(e.playerId);
        } else if (type === 'touchEnded' && touchingIds.has(e.partId)) touchingIds.get(e.partId).delete(e.playerId);
        const fns = ({ touch: touchHandlers, touchEnded: touchEndedHandlers, click: clickHandlers })[type].get(e.partId);
        if (!p || !fns) break;
        const part = wrapPart(e.partId);
        for (const fn of fns.slice()) {
          if (!partData.has(e.partId)) break; // 앞 핸들러가 블록을 지웠으면 멈춤
          if (type === 'touch') safeCall(fn, p, part, e.side);
          else safeCall(fn, p, part);
        }
        break;
      }
      case 'respawn': {
        const p = playerObjs.get(e.playerId);
        if (!p) break;
        for (const fn of respawnHandlers.slice()) safeCall(fn, p);
        break;
      }
      case 'chat': {
        const p = playerObjs.get(e.playerId);
        if (!p) break;
        for (const fn of chatHandlers.slice()) safeCall(fn, p, e.text);
        break;
      }
      case 'key': {
        const p = playerObjs.get(e.playerId);
        const fns = keyHandlers.get(e.key);
        if (!p || !fns) break;
        for (const fn of fns.slice()) safeCall(fn, p);
        break;
      }
      case 'answer': {
        const ask = asks.get(e.playerId);
        if (ask && ask.id === e.id) endAsk(e.playerId, ask.choices[e.choice]);
        break;
      }
      case 'fetch': {
        const f = pendingFetches.get(e.id);
        if (!f) break;
        pendingFetches.delete(e.id);
        if (e.error) { f.reject(new Error(e.error)); break; }
        const r = parse(e.response);
        f.resolve(Object.freeze({
          status: r.status,
          ok: r.status >= 200 && r.status < 300,
          headers: Object.freeze(r.headers),
          text: r.text,
          json() { return parse(r.text); },
        }));
        break;
      }
      case 'purchase': {
        const p = playerObjs.get(e.playerId);
        // 그 사이 나갔으면 다음에 들어올 때 owned 로 받는다. 같은 알림이 두 번 와도 효과는 한 번만 준다
        if (!p || p.owns(e.code)) break;
        playerOwned.get(p.id).add(e.code);
        for (const fn of purchaseHandlers.slice()) safeCall(fn, p, e.code);
        break;
      }
      case 'noun': {
        const c = pendingNounChecks.get(e.id);
        if (!c) break;
        pendingNounChecks.delete(e.id);
        if (e.error) c.reject(new Error(e.error));
        else c.resolve(e.noun === true);
        break;
      }
      case 'randomNoun': {
        const c = pendingNounChecks.get(e.id);
        if (!c) break;
        pendingNounChecks.delete(e.id);
        if (e.error) c.reject(new Error(e.error));
        else c.resolve(typeof e.word === 'string' ? e.word : null);
        break;
      }
      case 'vocabulary': {
        const resolve = pendingSaves.get(e.id);
        if (!resolve) break;
        pendingSaves.delete(e.id);
        resolve(Object.freeze(e.error ? { ok: false, reason: e.error } : { ok: true }));
        break;
      }
      case 'moved': {
        for (const id of e.ids) {
          partData.get(id).position = parse(host.partPosition(id));
          endMove(id, true);
        }
        break;
      }
      case 'timer': {
        const t = timers.get(e.id);
        if (!t) break;
        if (!t.repeat) timers.delete(e.id);
        safeCall(t.fn);
        break;
      }
    }
  };
  return Object.freeze({ dispatch, defineModule, apiNames: Object.keys(api).join() });
})
