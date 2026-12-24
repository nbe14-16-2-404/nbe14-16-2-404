// 게임 한 판(웹소켓 연결 + 3D 장면 + 키보드 입력). React를 모르는 코드다. 데모의 play.js를 옮겼다.
//
// 흐름
//  1. 웹소켓 연결 → 서버가 init(맵 전체 + 플레이어 목록)을 보낸다.
//  2. 매 프레임: 내 캐릭터는 여기서 바로 움직이고(입력 지연 없음), 위치를 초당 20번 서버에 보낸다.
//  3. 서버 tick(초당 20번): 다른 플레이어 위치 + 스크립트가 바꾼 블록만 받아서 반영한다.
//  4. 서버가 teleport를 보내면(리스폰 등) 내 캐릭터를 그 자리로 옮긴다.
//
// three가 커서, 이 파일은 플레이 화면에서만 import()로 불러온다.
import * as THREE from "three";

// 에디터(정적 파일)와 같은 엔진을 쓴다. 그래서 에디터에서 본 모습이 플레이 화면과 같다.
import {
  GRAVITY,
  JUMP_SPEED,
  SceneView,
  WALK_SPEED,
  addBubble,
  createAvatar,
  disposeAvatar,
  moveAndCollide,
  setAvatarColor,
  setAvatarScale,
  setAvatarTransparency,
  shownTransparency,
} from "../../../public/studio/engine.js";
import { animateMascot, attachMascot } from "../../../public/studio/mascot.js";
import { Bubbles } from "./bubbles";
import { ClickGesture, canReach } from "./click";
import { keyToSend } from "./keyInput";
import type {
  ClientMessage,
  InitMessage,
  RoomPlayer,
  ServerMessage,
  Vec3,
} from "./messages";
import { Follower, PartMotion, moveWithParts, ridingOf } from "./partMotion";
import { halfOf, isStuck, liftOf, placeResized } from "./playerSize";
import { isRejected, watchSilence } from "./reconnect";

const SEND_INTERVAL = 0.05; // 초
// 다른 사람이 위아래로 이보다 빨리 움직이면(칸/초) 점프나 추락으로 본다
const AIR_SPEED = 4;
// 점프 꼭대기에서는 잠깐 느려진다. 그때 선 자세로 깜빡이지 않게 이만큼(ms) 더 공중으로 본다
const AIR_HOLD = 200;
// variableJump일 때 Space를 떼면 올라가는 속도를 뛰는 힘의 이 비율까지 줄인다
const JUMP_CUT_RATIO = 0.4;

type Me = {
  id: string;
  pos: Vec3;
  vel: Vec3;
  n: number;
  grounded: boolean;
  walkSpeed: number;
  jumpPower: number;
  variableJump: boolean;
  /** Space를 떼고 있으면 이보다 빠르게 올라가지 못한다. 직접 뛴 점프가 아니면 Infinity */
  cutSpeed: number;
  /** 다음 프레임에 튕겨 오를 힘. 없으면 0 */
  launch: number;
  /** 스크립트가 정한 크기. 자리가 없으면 bodyScale이 아직 따라가지 못한다 */
  scale: number;
  /** 지금 크기 */
  bodyScale: number;
  yaw: number;
  avatar: THREE.Group;
};

type Other = {
  avatar: THREE.Group;
  follower: Follower;
  yaw: number;
  scale: number;
  /** 이 시각까지는 공중에 있는 것으로 본다 */
  airUntil: number;
};

type Handlers = {
  /** 서버 메시지. 글자로 보여 줄 것(채팅, 순위표 등)은 화면이 그린다 */
  onMessage: (message: ServerMessage) => void;
  /**
   * 서버가 끊었거나, 연결이나 3D 화면 만들기에 실패했을 때. stop()으로 끊으면 부르지 않는다.
   * canRetry는 다시 연결하면 될 수도 있는지. 서버가 거절했거나 3D 화면을 못 여는 브라우저면 false
   */
  onClose: (reason: string, canRetry: boolean) => void;
  /** Enter나 /를 눌렀을 때 */
  onOpenChat: () => void;
};

export type PlaySession = {
  sendChat: (text: string) => void;
  /** 구매 확인 창을 닫았다고 알린다. 알리지 않으면 서버가 창을 다시 띄워 주지 않는다 */
  sendPurchaseClosed: () => void;
  sendAnswer: (questionId: number, choice: number) => void;
  stop: () => void;
};

export function startPlaySession(
  container: HTMLElement,
  socketUrl: string,
  { onMessage, onClose, onOpenChat }: Handlers,
): PlaySession {
  let view: SceneView | null = null;
  let motion: PartMotion | null = null;
  let me: Me | null = null;
  const others = new Map<string, Other>();
  const bubbles = new Bubbles();
  const keys = new Set<string>();
  let camYaw = 0;
  let camDist = 22;
  let dragging = false;
  // 스크립트가 클릭을 받는 블록
  const clickable = new Set<string>();
  const gesture = new ClickGesture();
  // 스크립트가 받는 키. 다시 연결하면 세션을 새로 만들므로 옛 목록이 남지 않는다
  const scriptKeys = new Set<string>();
  // 마우스가 있는 자리. 아직 움직인 적이 없으면 null
  let pointer: { x: number; y: number } | null = null;
  let frameId = 0;
  let last = 0;
  let sendAcc = 0;

  // stop() 한 번으로 아래에서 단 이벤트가 모두 떨어지게 한다.
  const listeners = new AbortController();
  const { signal } = listeners;

  const ws = new WebSocket(socketUrl);
  const send = (message: ClientMessage) => {
    if (ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify(message));
  };

  const stop = () => {
    listeners.abort();
    cancelAnimationFrame(frameId);
    silenceWatch.stop();
    ws.close();
    container.style.cursor = "";
    for (const id of [...others.keys()]) removeOther(id);
    if (me) {
      bubbles.hide(me.id);
      // 장면에서 빼 두면, 아직 받는 중인 마스코트가 끝난 화면에 붙지 않는다
      view?.scene.remove(me.avatar);
      disposeAvatar(me.avatar);
    }
    me = null;
    view?.dispose();
    view = null;
  };

  const silenceWatch = watchSilence(
    () => view !== null,
    () => {
      stop();
      onClose("", true);
    },
  );

  // ---------------------------------------------------------------- 서버 메시지
  ws.addEventListener(
    "message",
    (e) => {
      silenceWatch.heard();
      const m = JSON.parse(e.data) as ServerMessage;
      applyToScene(m);
      // tick은 키 설명이 바뀐 때만 넘긴다. 초당 20번 오므로 다 넘기면 화면(React)이 그때마다 다시 그려진다.
      // 장면을 만들지 못해 위에서 끝났을 때도 알리지 않는다.
      if ((m.t !== "tick" || m.keyLabels) && !signal.aborted) onMessage(m);
    },
    { signal },
  );

  ws.addEventListener(
    "close",
    (e) => {
      stop();
      onClose(e.reason, !isRejected(e.code));
    },
    { signal },
  );

  function applyToScene(m: ServerMessage) {
    switch (m.t) {
      case "init":
        return onInit(m);
      case "tick":
        for (const p of m.players) {
          const other = others.get(p.id);
          if (other) {
            other.follower.receive(p.p, p.on);
            other.yaw = p.r;
          }
        }
        for (const part of m.parts ?? [])
          motion?.update(part, performance.now());
        for (const id of m.removed ?? []) {
          motion?.remove(id);
          view?.removePart(id);
          clickable.delete(id);
        }
        for (const id of m.clickable ?? []) clickable.add(id);
        for (const key of m.keys ?? []) scriptKeys.add(key);
        for (const { id, color } of m.colors ?? []) {
          const avatar = avatarOf(id);
          if (avatar) setAvatarColor(avatar, color);
        }
        for (const { id, transparency } of m.transparencies ?? [])
          fadeAvatar(id, transparency);
        for (const { id, scale } of m.scales ?? []) resizeOther(id, scale);
        return;
      case "join":
        return addOther(m.player);
      case "leave":
        return removeOther(m.id);
      case "teleport":
        if (!me) return;
        me.pos = [...m.p];
        me.vel = [0, 0, 0];
        me.launch = 0;
        me.n = m.n;
        // 커진 몸이 들어갈 수 없는 자리면 처음 크기로 놓고, 자리를 찾아 다시 키운다
        if (
          me.bodyScale > 1 &&
          view &&
          isStuck(me.pos, me.bodyScale, view.parts.values())
        )
          setBodyScale(me, 1);
        return;
      case "chat":
        return showBubble(m.id, m.text);
      case "movement":
        if (!me) return;
        me.walkSpeed = m.walkSpeed;
        me.jumpPower = m.jumpPower;
        me.variableJump = m.variableJump ?? false;
        return;
      case "launch":
        // 바로 속도를 바꾸지 않는다. 땅에서 Space를 누르고 있으면 다음 프레임의 점프가 덮어쓴다
        // grounded를 먼저 false로 바꾸면 올라오는 발판에 실려 가지 못하고 파묻힌다
        if (me) me.launch = m.power;
        return;
      case "scale":
        if (me) me.scale = m.scale;
    }
  }

  function onInit(m: InitMessage) {
    if (view) return;

    try {
      view = new SceneView(container, {
        dimension: m.dimension,
        background: m.skyColor,
      });
    } catch {
      // 브라우저가 WebGL을 못 쓰는 경우. 그냥 두면 "연결 중"에 멈춘 채 방의 자리만 차지한다.
      stop();
      onClose("이 브라우저에서 3D 화면을 열 수 없어요.", false);
      return;
    }
    motion = new PartMotion(view);
    for (const part of m.parts) view.upsertPart(part);
    // 백엔드가 아직 옛 버전이면 clickable과 keys가 없다.
    for (const id of m.clickable ?? []) clickable.add(id);
    for (const key of m.keys ?? []) scriptKeys.add(key);
    for (const p of m.players) {
      if (p.id !== m.you) {
        addOther(p);
        continue;
      }
      me = {
        id: p.id,
        pos: [...p.p],
        vel: [0, 0, 0],
        n: m.n,
        grounded: false,
        walkSpeed: WALK_SPEED,
        jumpPower: JUMP_SPEED,
        variableJump: false,
        cutSpeed: Infinity,
        launch: 0,
        scale: 1,
        bodyScale: 1,
        yaw: 0,
        avatar: createAvatar(p.name, p.color),
      };
      view.scene.add(me.avatar);
      // 기다리지 않는다. 받는 동안에도 상자 캐릭터로 바로 놀 수 있다
      void attachMascot(me.avatar);
    }
    last = performance.now();
    frameId = requestAnimationFrame(frame);
  }

  function addOther(p: RoomPlayer) {
    if (!view || others.has(p.id) || p.id === me?.id) return;
    const avatar = createAvatar(p.name, p.color);
    avatar.position.set(...p.p);
    view.scene.add(avatar);
    void attachMascot(avatar);
    const scale = p.scale ?? 1;
    setAvatarScale(avatar, scale);
    others.set(p.id, {
      avatar,
      follower: new Follower(p.p),
      yaw: 0,
      scale,
      airUntil: 0,
    });
    fadeAvatar(p.id, p.transparency ?? 0);
  }

  function resizeOther(id: string, scale: number) {
    const other = others.get(id);
    if (!other) return;
    other.follower.lift(liftOf(other.scale, scale));
    other.scale = scale;
    setAvatarScale(other.avatar, scale);
  }

  function setBodyScale(me: Me, scale: number) {
    me.bodyScale = scale;
    setAvatarScale(me.avatar, scale);
  }

  /** 스크립트가 정한 크기로 바꾼다. 자리가 없으면 그대로 두고 다음 프레임에 다시 본다 */
  function resizeMe(view: SceneView, me: Me) {
    if (me.scale === me.bodyScale) return;
    const pos = placeResized(
      me.pos,
      me.bodyScale,
      me.scale,
      view.parts.values(),
      view.dimension === "2d",
    );
    if (!pos) return;
    me.pos = pos;
    setBodyScale(me, me.scale);
  }

  function avatarOf(id: string) {
    return id === me?.id ? me.avatar : others.get(id)?.avatar;
  }

  function fadeAvatar(id: string, transparency: number) {
    const avatar = avatarOf(id);
    if (avatar)
      setAvatarTransparency(
        avatar,
        shownTransparency(transparency, id === me?.id),
      );
  }

  /** 말한 캐릭터의 머리 위에 띄운다 */
  function showBubble(id: string, text: string) {
    const avatar = avatarOf(id);
    if (!avatar) return;
    bubbles.show(id, performance.now(), () => {
      const sprite = addBubble(avatar, text);
      return () => {
        sprite.removeFromParent();
        disposeAvatar(sprite);
      };
    });
  }

  function removeOther(id: string) {
    const other = others.get(id);
    if (!other) return;
    bubbles.hide(id);
    view?.scene.remove(other.avatar);
    disposeAvatar(other.avatar);
    others.delete(id);
  }

  // ---------------------------------------------------------------- 입력
  window.addEventListener(
    "keydown",
    (e) => {
      // 채팅 입력 중이거나 버튼을 고른 상태, 구매 확인 창이 떠 있는 상태면 캐릭터를 움직이지 않는다.
      if (
        e.target instanceof Element &&
        e.target.closest("input, button, a, dialog")
      )
        return;
      // Cmd+A 같은 단축키는 keyup이 오지 않기도 해서, 받으면 계속 걸어간다.
      if (e.metaKey || e.ctrlKey || e.altKey) return;
      if (e.key === "Enter" || e.key === "/") {
        e.preventDefault();
        keys.clear();
        onOpenChat();
        return;
      }
      if (e.code === "Space" || e.code.startsWith("Arrow")) e.preventDefault();
      keys.add(e.code);
      const key = keyToSend(e, scriptKeys);
      if (key) send({ t: "key", key });
    },
    { signal },
  );
  window.addEventListener("keyup", (e) => keys.delete(e.code), { signal });
  window.addEventListener("blur", () => keys.clear(), { signal });

  container.addEventListener(
    "pointerdown",
    (e) => {
      dragging = true;
      gesture.down(e.button);
    },
    { signal },
  );
  window.addEventListener(
    "pointerup",
    (e) => {
      dragging = false;
      if (!gesture.up()) return;
      const id = clickableAt(e.clientX, e.clientY);
      if (id) send({ t: "click", id });
    },
    { signal },
  );
  window.addEventListener(
    "pointermove",
    (e) => {
      pointer = { x: e.clientX, y: e.clientY };
      gesture.move(e.movementX, e.movementY);
      if (dragging) camYaw -= e.movementX * 0.006;
    },
    { signal },
  );

  /** 그 자리에 보이는 블록이 클릭을 받고 가까이 있으면 그 id. 아니면 null */
  function clickableAt(x: number, y: number) {
    if (!view || !me || clickable.size === 0) return null;
    const id = view.partAt(x, y, (partId: string) => clickable.has(partId));
    if (id === null || !clickable.has(id)) return null;
    const part = view.parts.get(id);
    return part && canReach(me.pos, part) ? id : null;
  }
  container.addEventListener(
    "wheel",
    (e) => {
      e.preventDefault();
      if (!view) return;
      const zoom = e.deltaY > 0 ? 1.1 : 0.9;
      if (view.dimension === "2d") {
        view.orthoHeight = Math.min(80, Math.max(16, view.orthoHeight * zoom));
        view.resize();
      } else {
        camDist = Math.min(60, Math.max(8, camDist * zoom));
      }
    },
    { signal, passive: false },
  );

  // ---------------------------------------------------------------- 프레임
  function frame(now: number) {
    if (!view) return;
    const dt = Math.min(0.05, (now - last) / 1000);
    last = now;

    moveParts(view, now);
    if (me) {
      resizeMe(view, me);
      stepMe(view, me, dt);
      const speed = Math.hypot(me.vel[0], me.vel[2]);
      animateMascot(me.avatar, speed, me.grounded, dt);
      updateCamera(view, me);
    }
    for (const other of others.values()) {
      const [px, py, pz] = other.follower.pos;
      // 서버에서 받은 위치 쪽으로 부드럽게 따라간다 (보간)
      other.follower.advance(view.parts, Math.min(1, dt * 12));
      const [x, y, z] = other.follower.pos;
      other.avatar.position.set(x, y, z);
      other.avatar.rotation.y = other.yaw;
      // 서버는 속도와 점프 여부를 주지 않아서, 위치가 바뀐 만큼으로 짐작한다
      const seconds = Math.max(dt, 0.001); // 0으로 나누지 않게
      const speed = Math.hypot(x - px, z - pz) / seconds;
      if (Math.abs(y - py) / seconds > AIR_SPEED)
        other.airUntil = now + AIR_HOLD;
      animateMascot(other.avatar, speed, now > other.airUntil, dt);
    }
    bubbles.expire(now);
    view.render();

    sendAcc += dt;
    if (me && motion && sendAcc >= SEND_INTERVAL) {
      sendAcc = 0;
      const [x, y, z] = me.pos.map((v) => Math.round(v * 1000) / 1000);
      const on = ridingOf(
        me.pos,
        me.grounded,
        motion,
        view.parts,
        halfOf(me.bodyScale),
      );
      send({ t: "pos", n: me.n, p: [x, y, z], r: me.yaw, s: me.bodyScale, on });
      // 마우스를 가만히 두어도 캐릭터나 블록이 움직이면 가리키는 블록이 바뀐다.
      const canClick =
        !dragging && pointer && clickableAt(pointer.x, pointer.y);
      container.style.cursor = canClick ? "pointer" : "";
    }
    frameId = requestAnimationFrame(frame);
  }

  /** a를 누르면 1, b를 누르면 -1, 둘 다면 0 */
  const axis = (a: string[], b: string[]) =>
    Number(a.some((c) => keys.has(c))) - Number(b.some((c) => keys.has(c)));

  function moveParts(view: SceneView, now: number) {
    if (!motion) return;
    if (!me) return void motion.advance(now);
    const is2d = view.dimension === "2d";
    moveWithParts(
      me.pos,
      me.grounded,
      motion,
      view.parts,
      now,
      is2d,
      halfOf(me.bodyScale),
    );
  }

  function stepMe(view: SceneView, me: Me, dt: number) {
    const is2d = view.dimension === "2d";
    const right = axis(["KeyD", "ArrowRight"], ["KeyA", "ArrowLeft"]);
    let ix = right;
    let iz = 0;
    if (!is2d) {
      // 카메라 기준 앞/오른쪽 방향으로 바꾼다
      const fwd = axis(["KeyW", "ArrowUp"], ["KeyS", "ArrowDown"]);
      ix = -Math.sin(camYaw) * fwd + Math.cos(camYaw) * right;
      iz = -Math.cos(camYaw) * fwd - Math.sin(camYaw) * right;
      const len = Math.hypot(ix, iz);
      if (len > 1) {
        ix /= len;
        iz /= len;
      }
    }
    me.vel[0] = ix * me.walkSpeed;
    me.vel[2] = iz * me.walkSpeed;
    if (ix !== 0 || iz !== 0) me.yaw = Math.atan2(-ix, -iz);
    if (me.launch > 0) {
      me.vel[1] = me.launch;
      me.launch = 0;
      me.cutSpeed = Infinity;
    } else if (keys.has("Space") && me.grounded) {
      me.vel[1] = me.jumpPower;
      me.cutSpeed = me.variableJump ? me.jumpPower * JUMP_CUT_RATIO : Infinity;
    } else if (!keys.has("Space")) {
      me.vel[1] = Math.min(me.vel[1], me.cutSpeed);
    }
    me.vel[1] = Math.max(-80, me.vel[1] - GRAVITY * dt);

    me.grounded = moveAndCollide(
      me.pos,
      me.vel,
      dt,
      [...view.parts.values()],
      is2d,
      halfOf(me.bodyScale),
    );
    me.avatar.position.set(...me.pos);
    me.avatar.rotation.y = me.yaw;
  }

  function updateCamera(view: SceneView, me: Me) {
    const [x, , z] = me.pos;
    // 크기가 바뀌어도 화면이 튀지 않게, 발에서 잰 높이를 본다
    const y = me.pos[1] - liftOf(1, me.bodyScale);
    if (view.dimension === "2d") {
      view.ortho.position.set(x, y + 3, view.ortho.position.z);
      view.ortho.lookAt(x, y + 3, 0);
      return;
    }
    view.persp.position.set(
      x + Math.sin(camYaw) * camDist,
      y + camDist * 0.45,
      z + Math.cos(camYaw) * camDist,
    );
    view.persp.lookAt(x, y + 2, z);
  }

  return {
    sendChat: (text) => send({ t: "chat", text }),
    sendPurchaseClosed: () => send({ t: "purchaseClosed" }),
    sendAnswer: (id, choice) => send({ t: "answer", id, choice }),
    stop,
  };
}
