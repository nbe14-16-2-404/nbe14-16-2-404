// 서버가 보낸 웹소켓 메시지가 장면에 반영되는지. 실행: pnpm test
// playSession.ts를 그대로 돌린다. 브라우저에만 있는 것(WebGL, 웹소켓, 화면 갱신)만 가짜로 바꾼다.
import assert from "node:assert/strict";
import { registerHooks } from "node:module";
import { afterEach, beforeEach, mock, test } from "node:test";

/** 그리지는 않고, 무엇을 그리려고 했는지만 남긴다 */
globalThis.FakeRenderer = class {
  shadowMap = {};
  domElement = {
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 800, height: 600 }),
    remove: () => canvases.delete(this.domElement),
  };
  setPixelRatio() {}
  setSize() {}
  render(scene, camera) {
    scene.updateMatrixWorld();
    camera.updateMatrixWorld();
    drawn = { scene, camera };
  }
  dispose() {}
  forceContextLoss() {}
};

const fakeThree = `data:text/javascript,${encodeURIComponent(
  `export * from "${import.meta.resolve("three")}";
   export const WebGLRenderer = globalThis.FakeRenderer;`,
)}`;
registerHooks({
  resolve: (specifier, context, nextResolve) => {
    if (specifier === "three") return nextResolve(fakeThree, context);
    // Node는 확장자 없는 import를 모른다
    const needsTs = /^\.\.?\//.test(specifier) && !/\.\w+$/.test(specifier);
    return nextResolve(needsTs ? `${specifier}.ts` : specifier, context);
  },
});
const { startPlaySession } =
  await import("../../src/domain/play/playSession.ts");

const OPEN = 1;

class FakeSocket extends EventTarget {
  readyState = OPEN;
  sent = [];
  send(data) {
    this.sent.push(JSON.parse(data));
  }
  close() {
    this.readyState = 3;
  }
}

/** 캔버스에 쓴 글자를 texts에 남긴다. 이름표와 말풍선의 글자를 확인할 때 쓴다 */
function createCanvas() {
  const texts = [];
  const known = {
    fillText: (text) => texts.push(text),
    measureText: (text) => ({ width: text.length * 10 }),
  };
  const context = new Proxy(known, {
    get: (target, key) => target[key] ?? (() => {}),
    set: () => true,
  });
  return { texts, getContext: () => context };
}

let socket;
let canvases; // 화면에 붙어 있는 캔버스
let drawn; // 마지막으로 그린 장면과 카메라
let now;
let nextFrame;
let container;
let calls; // 화면(React)에 알린 것
let session;

beforeEach(() => {
  mock.timers.enable({ apis: ["setInterval"] });
  now = 1000;
  mock.method(performance, "now", () => now);
  nextFrame = null;
  canvases = new Set();
  drawn = null;
  calls = [];
  container = Object.assign(new EventTarget(), {
    clientWidth: 800,
    clientHeight: 600,
    style: {},
    appendChild: (canvas) => canvases.add(canvas),
  });
  Object.assign(globalThis, {
    window: new EventTarget(),
    document: { createElement: createCanvas },
    Element: class {},
    ResizeObserver: class {
      observe() {}
      disconnect() {}
    },
    WebSocket: Object.assign(
      function () {
        return (socket = new FakeSocket());
      },
      { OPEN },
    ),
    requestAnimationFrame: (callback) => {
      nextFrame = callback;
      return 1;
    },
    cancelAnimationFrame: () => {
      nextFrame = null;
    },
  });
  session = startPlaySession(container, "ws://test", {
    onMessage: (m) => calls.push(m.t),
    onClose: () => calls.push("close"),
    onOpenChat: () => calls.push("openChat"),
  });
});

afterEach(() => {
  session.stop();
  mock.timers.reset();
  mock.restoreAll();
});

const receive = (message) =>
  socket.dispatchEvent(
    new MessageEvent("message", { data: JSON.stringify(message) }),
  );

/** 화면을 count번 그린다. 한 번에 50ms씩 흐른다 */
function runFrames(count = 1) {
  for (let i = 0; i < count; i++) {
    now += 50;
    nextFrame(now);
  }
}

const input = (target, type, props) =>
  target.dispatchEvent(
    Object.assign(new Event(type, { cancelable: true }), props),
  );

const partOf = (id) =>
  drawn.scene.children.find((o) => o.userData.partId === id);

/** 캐릭터 위에 뜬 글자. 첫 번째가 이름표고 그 뒤가 말풍선이다 */
const textsOver = (avatar) =>
  avatar.children
    .filter((o) => o.isSprite)
    .map((o) => o.material.map.image.texts.join(""));

const avatarsOf = (name) =>
  drawn.scene.children.filter(
    (o) => o.userData.body && textsOver(o)[0] === name,
  );

/** 캐릭터의 모습. 없거나 둘 이상이면 실패한다 */
function look(name) {
  const avatars = avatarsOf(name);
  assert.equal(avatars.length, 1, `${name}의 캐릭터 수`);
  const [avatar] = avatars;
  return {
    p: round(avatar.position.toArray()),
    color: colorOf(avatar.userData.body),
    bubbles: textsOver(avatar).slice(1),
  };
}

const colorOf = (mesh) => {
  const material = mesh.userData.base ?? mesh.material;
  return `#${material.color.getHexString()}`;
};

// 땅과 겹치지 않게 띄우는 0.0001 같은 차이는 버린다. 0을 더하면 -0이 0이 된다
const round = (p) => p.map((v) => Number(v.toFixed(2)) + 0);

const FLOOR = {
  id: "floor",
  position: [0, -0.5, 0],
  size: [100, 1, 100],
  color: "#00ff00",
};
const block = (id, x) => ({
  id,
  position: [x, 2, -4],
  size: [2, 2, 2],
  color: "#0000ff",
});
const ME = { id: "p1", name: "하준", color: "#110000", p: [0, 2, 0] };
const OTHER = { id: "p2", name: "서연", color: "#220000", p: [10, 2, 0] };

/** 방에 들어가 첫 화면까지 그린다 */
function enter(init) {
  receive({
    t: "init",
    you: ME.id,
    n: 1,
    title: "게임",
    draft: false,
    dimension: "3d",
    parts: [FLOOR, block("a", -4), block("b", 4)],
    clickable: [],
    keys: [],
    players: [OTHER, ME],
    ...init,
  });
  runFrames();
}

test("init을 받으면 블록과 캐릭터가 생기고, 내 캐릭터만 내 키로 움직인다", () => {
  enter();

  assert.deepEqual(partOf("a").position.toArray(), [-4, 2, -4]);
  assert.equal(colorOf(partOf("b")), "#0000ff");
  assert.deepEqual(look("하준"), {
    p: [0, 2, 0],
    color: "#110000",
    bubbles: [],
  });
  assert.deepEqual(look("서연"), {
    p: [10, 2, 0],
    color: "#220000",
    bubbles: [],
  });

  input(window, "keydown", { code: "KeyD", key: "d" });
  runFrames();

  assert.deepEqual(look("하준").p, [0.8, 2, 0]);
  assert.deepEqual(look("서연").p, [10, 2, 0]);
});

test("tick의 자리는 다른 사람에게만 반영하고, 내 자리는 덮어쓰지 않는다", () => {
  enter();

  receive({
    t: "tick",
    players: [
      { id: ME.id, p: [-20, 2, 0], r: 2 },
      { id: OTHER.id, p: [12, 2, 5], r: 1 },
    ],
  });
  runFrames(20);

  assert.deepEqual(look("하준").p, [0, 2, 0]);
  assert.equal(avatarsOf("하준")[0].rotation.y, 0);
  assert.deepEqual(look("서연").p, [12, 2, 5]);
  assert.equal(avatarsOf("서연")[0].rotation.y, 1);
});

test("tick의 색은 나와 다른 사람 가운데 그 id의 캐릭터에만 반영한다", () => {
  enter();

  receive({
    t: "tick",
    players: [],
    colors: [{ id: ME.id, color: "#ff0000" }],
  });
  assert.equal(look("하준").color, "#ff0000");
  assert.equal(look("서연").color, OTHER.color);

  receive({
    t: "tick",
    players: [],
    colors: [{ id: OTHER.id, color: "#00ffff" }],
  });
  assert.equal(look("하준").color, "#ff0000");
  assert.equal(look("서연").color, "#00ffff");
});

test("먼저 와 있던 사람의 투명도와 tick의 투명도를 반영하고, 내 캐릭터는 다 사라지지 않는다", () => {
  const seen = (name) => {
    const [avatar] = avatarsOf(name);
    return avatar.visible && round([avatar.userData.body.material.opacity])[0];
  };
  enter({ players: [{ ...OTHER, transparency: 1 }, ME] });
  assert.deepEqual([seen("하준"), seen("서연")], [1, false]);

  receive({
    t: "tick",
    players: [],
    transparencies: [
      { id: OTHER.id, transparency: 0.2 },
      { id: ME.id, transparency: 1 },
    ],
  });
  assert.deepEqual([seen("하준"), seen("서연")], [0.3, 0.8]);
});

/** 캐릭터 몸의 크기(배)와 발의 높이, 이름표의 높이 */
function shape(name) {
  const [avatar] = avatarsOf(name);
  const scale = avatar.userData.figure.scale.y;
  const label = avatar.children.find((o) => o.isSprite);
  const y = avatar.position.y;
  return round([scale, y - 2 * scale, y + label.position.y]);
}
const lastPos = () => socket.sent.findLast((m) => m.t === "pos");

test("scale을 받으면 발은 그대로 두고 몸만 커지고, 커진 크기를 위치와 함께 보낸다", () => {
  enter();
  assert.deepEqual(shape("하준"), [1, 0, 5.2]);

  receive({ t: "scale", scale: 2 });
  runFrames(2);
  assert.deepEqual(shape("하준"), [2, 0, 9.2]);
  assert.equal(lastPos().s, 2);
  assert.deepEqual(round(lastPos().p), [0, 4, 0]);

  receive({ t: "scale", scale: 0.5 });
  runFrames(2);
  assert.deepEqual(shape("하준"), [0.5, 0, 3.2]);
  assert.equal(lastPos().s, 0.5);
});

test("커진 몸은 블록에 부딪히는 크기도 크다", () => {
  const wall = { ...block("wall", 8), position: [8, 6, 0], size: [2, 2, 9] };
  enter({ parts: [FLOOR, wall] }); // 벽의 밑면은 높이 5라, 키가 4면 밑으로 지나간다
  receive({ t: "scale", scale: 1.5 });
  input(window, "keydown", { code: "KeyD", key: "d" });
  runFrames(40);
  assert.deepEqual(look("하준").p, [5.5, 3, 0]);

  receive({ t: "scale", scale: 1 });
  runFrames(10);
  assert.ok(look("하준").p[0] > 9);
});

test("천장이 낮으면 커지지 않고, 벗어나면 커진다", () => {
  const roof = { ...block("roof", 0), position: [0, 5.5, 0], size: [6, 2, 6] };
  enter({ parts: [FLOOR, roof] });
  receive({ t: "scale", scale: 2 });
  runFrames(5);
  assert.deepEqual(shape("하준").slice(0, 2), [1, 0]);
  assert.equal(lastPos().s, 1);

  input(window, "keydown", { code: "KeyD", key: "d" });
  runFrames(20);
  assert.deepEqual(shape("하준").slice(0, 2), [2, 0]);
});

test("커진 채 천장이 낮은 자리로 순간이동하면, 지붕에 올라가지 않고 처음 크기로 선다", () => {
  const roof = {
    ...block("roof", 20),
    position: [20, 5.5, 0],
    size: [6, 1, 6],
  };
  enter({ parts: [FLOOR, roof] });
  receive({ t: "scale", scale: 2 });
  runFrames(2);
  receive({ t: "teleport", p: [20, 2.05, 0], n: 2 });
  runFrames(10);
  assert.deepEqual(look("하준").p, [20, 2, 0]);
  assert.deepEqual(shape("하준").slice(0, 2), [1, 0]);
});

test("커진 채 낀 자리로 순간이동하면, 발을 처음 크기에 맞춰 놓고 다시 커진다", () => {
  enter();
  receive({ t: "scale", scale: 2 });
  runFrames(2);
  receive({ t: "teleport", p: [20, 2, 0], n: 2 });
  runFrames(2);
  assert.deepEqual(look("하준").p, [20, 4, 0]);
  assert.deepEqual(shape("하준").slice(0, 2), [2, 0]);
});

test("다른 사람의 크기는 init과 tick의 값을 쓰고, 바뀔 때 발이 땅에 묻히지 않는다", () => {
  enter({ players: [{ ...OTHER, p: [10, 3, 0], scale: 1.5 }, ME] });
  assert.deepEqual(shape("서연").slice(0, 2), [1.5, 0]);

  receive({
    t: "tick",
    players: [{ id: OTHER.id, p: [10, 6, 0], r: 0 }],
    scales: [{ id: OTHER.id, scale: 3 }],
  });
  runFrames();
  assert.deepEqual(shape("서연").slice(0, 2), [3, 0]);
  assert.deepEqual(shape("하준").slice(0, 2), [1, 0]);
});

test("tick의 블록은 바뀐 모습으로 옮겨 가고, 움직이던 중에도 지울 수 있다", () => {
  enter();
  const moved = { ...block("a", -4), position: [-4, 2, -9], color: "#ffff00" };
  receive({ t: "tick", players: [], parts: [moved, block("new", 20)] });

  assert.equal(colorOf(partOf("a")), "#ffff00");
  assert.ok(partOf("new"));
  runFrames(20);
  assert.deepEqual(round(partOf("a").position.toArray()), [-4, 2, -9]);

  receive({ t: "tick", players: [], parts: [block("a", -4)] });
  receive({ t: "tick", players: [], removed: ["a"] });
  runFrames();

  assert.equal(partOf("a"), undefined);
  assert.ok(partOf("b"));
});

test("클릭과 키는 스크립트가 받는 것만 보낸다. init에 있던 것과 tick으로 늘어난 것 모두", () => {
  /** 두 블록을 클릭하고 두 키를 누른 뒤 서버에 보낸 것 */
  const act = () => {
    socket.sent.length = 0;
    for (const id of ["a", "b"]) {
      const at = partOf(id).position.clone().project(drawn.camera);
      input(container, "pointerdown", { button: 0 });
      input(window, "pointerup", {
        clientX: ((at.x + 1) / 2) * 800,
        clientY: ((1 - at.y) / 2) * 600,
      });
    }
    input(window, "keydown", { code: "KeyQ", key: "q" });
    input(window, "keydown", { code: "KeyE", key: "e" });
    return socket.sent.map((m) => m.id ?? m.key);
  };
  enter({ clickable: ["a"], keys: ["Q"] });
  assert.deepEqual(act(), ["a", "Q"]);

  receive({ t: "tick", players: [], clickable: ["b"], keys: ["E"] });
  assert.deepEqual(act(), ["a", "b", "Q", "E"]);
});

test("들어온 사람의 캐릭터가 생기고 나가면 사라진다. 나간 사람의 소식이 늦게 와도 괜찮다", () => {
  enter({ players: [ME] });

  receive({ t: "join", player: OTHER });
  assert.deepEqual(look("서연").p, OTHER.p);
  assert.equal(look("서연").color, OTHER.color);

  receive({ t: "leave", id: OTHER.id });
  assert.equal(avatarsOf("서연").length, 0);

  receive({ t: "chat", id: OTHER.id, name: "서연", text: "안녕" });
  // 나간 사람에서 오류가 나면 그 뒤에 있는 내 색이 바뀌지 않는다
  receive({
    t: "tick",
    players: [{ id: OTHER.id, p: [1, 2, 3], r: 0 }],
    colors: [
      { id: OTHER.id, color: "#ffffff" },
      { id: ME.id, color: "#ff0000" },
    ],
  });
  runFrames();
  assert.equal(avatarsOf("서연").length, 0);
  assert.equal(look("하준").color, "#ff0000");
});

test("teleport를 받으면 떨어지던 속도를 버리고 그 자리로 가고, 새 번호로 위치를 보낸다", () => {
  enter({ parts: [] });
  runFrames(10);

  receive({ t: "teleport", p: [20, 50, 3], n: 2 });
  runFrames();

  // 0.15는 멈춘 상태에서 한 번 그리는 동안 떨어지는 거리
  assert.deepEqual(look("하준").p, [20, 49.85, 3]);
  assert.deepEqual(look("서연").p, OTHER.p);
  const { n, p } = socket.sent.at(-1);
  assert.deepEqual({ n, p }, { n: 2, p: [20, 49.85, 3] });
});

test("movement를 받으면 걷는 속도와 뛰는 힘이 바뀐다", () => {
  enter();

  receive({ t: "movement", walkSpeed: 40, jumpPower: 63 });
  input(window, "keydown", { code: "KeyD", key: "d" });
  input(window, "keydown", { code: "Space", key: " " });
  runFrames();

  // 0.05초 동안 옆으로 40 * 0.05, 위로 (63 - 중력 60 * 0.05) * 0.05
  assert.deepEqual(look("하준").p, [2, 5, 0]);
});

/** Space를 frames번 그리는 동안 눌렀다 뗐을 때 뛴 높이 */
function hop(frames) {
  let top = 0;
  input(window, "keydown", { code: "Space", key: " " });
  for (let i = 0; i < 30; i++) {
    if (i === frames) input(window, "keyup", { code: "Space", key: " " });
    runFrames();
    top = Math.max(top, look("하준").p[1] - ME.p[1]);
  }
  return top;
}

test("variableJump면 Space를 일찍 뗄수록 낮게 뛰고, 끄면 늘 같은 높이로 뛴다", () => {
  enter();
  const full = hop(1);
  assert.equal(hop(8), full);

  receive({ t: "movement", walkSpeed: 16, jumpPower: 22, variableJump: true });
  assert.equal(hop(8), full);
  const heights = [hop(1), hop(3), full];
  assert.deepEqual(
    heights,
    heights.toSorted((a, b) => a - b),
  );
  assert.ok(heights[0] < full / 2, `${heights}`);
  assert.ok(heights[1] < full, `${heights}`);

  // 옛 서버의 movement에는 variableJump가 없다
  receive({ t: "movement", walkSpeed: 16, jumpPower: 22 });
  assert.equal(hop(1), full);
});

test("launch는 땅에서도 공중에서도 그 힘으로 튕기고, Space를 떼도 낮아지지 않는다", () => {
  enter();
  receive({ t: "movement", walkSpeed: 16, jumpPower: 22, variableJump: true });
  // 0.05초 동안 (힘 - 중력 60 * 0.05) * 0.05
  const step = (power) => (power - 3) * 0.05;
  const height = () => look("하준").p[1] - ME.p[1];
  const near = (actual, expected) =>
    assert.ok(Math.abs(actual - expected) < 0.02, `${actual} ≠ ${expected}`);

  // 땅에서 Space를 누르고 있어도 점프가 아니라 튕기는 힘을 쓴다
  input(window, "keydown", { code: "Space", key: " " });
  receive({ t: "launch", power: 43 });
  runFrames();
  near(height(), step(43));
  input(window, "keyup", { code: "Space", key: " " });
  runFrames();
  near(height(), step(43) + step(40));

  // 떨어지는 중에도 그때까지의 속도를 버린다
  runFrames(16);
  const before = height();
  receive({ t: "launch", power: 23 });
  runFrames();
  near(height(), before + step(23));

  // 순간이동 앞의 것은 버리고, 뒤의 것은 옮긴 자리에서 튕긴다
  receive({ t: "launch", power: 60 });
  receive({ t: "teleport", p: [20, 50, 0], n: 2 });
  runFrames();
  assert.deepEqual(look("하준").p, [20, 49.85, 0]);
  receive({ t: "teleport", p: [20, 50, 0], n: 3 });
  receive({ t: "launch", power: 23 });
  runFrames();
  assert.deepEqual(look("하준").p, [20, 51, 0]);
});

test("올라가는 발판 위에서 튕겨도 발판에 걸려 밀려나지 않는다", () => {
  const lift = { ...FLOOR, id: "lift", size: [10, 1, 10] };
  enter({ parts: [lift] });
  receive({
    t: "tick",
    players: [],
    parts: [{ ...lift, position: [0, 3.5, 0] }],
  });
  input(window, "keydown", { code: "KeyD", key: "d" });
  receive({ t: "launch", power: 30 });
  runFrames();
  // 이번 프레임에 발판이 오른 만큼 실려 간 뒤 (30 - 3) * 0.05를 더 오른다
  const [x, y] = look("하준").p;
  const rise = partOf("lift").position.y - lift.position[1];
  assert.ok(rise > 0.1);
  assert.equal(x, 0.8);
  assert.ok(Math.abs(y - (2 + rise + 1.35)) < 0.02, `${y}`);
});

test("말풍선은 말한 사람의 머리 위에만 뜨고, 시간이 지나면 사라진다", () => {
  enter();
  const bubbles = () => [look("하준").bubbles, look("서연").bubbles];

  receive({ t: "chat", id: OTHER.id, name: "서연", text: "안녕" });
  assert.deepEqual(bubbles(), [[], ["안녕"]]);

  receive({ t: "chat", id: ME.id, name: "하준", text: "반가워" });
  assert.deepEqual(bubbles(), [["반가워"], ["안녕"]]);

  now += 6000;
  runFrames();
  assert.deepEqual(bubbles(), [[], []]);
});

test("메시지는 화면에도 알리되, tick은 키 설명이 바뀐 때만 알린다. Enter를 누르면 채팅창을 연다", () => {
  enter();
  receive({ t: "chat", id: ME.id, name: "하준", text: "안녕" });
  receive({ t: "tick", players: [] });
  assert.deepEqual(calls, ["init", "chat"]);

  receive({
    t: "tick",
    players: [],
    keyLabels: [{ key: "Q", label: "문 열기" }],
  });
  input(window, "keydown", { code: "Enter", key: "Enter" });
  assert.deepEqual(calls, ["init", "chat", "tick", "openChat"]);
});

test("stop()을 부르면 화면과 연결을 정리하고, 그 뒤에 온 메시지와 입력은 무시한다", () => {
  enter();
  assert.equal(canvases.size, 1);
  calls.length = 0;

  session.stop();

  assert.equal(canvases.size, 0);
  assert.equal(nextFrame, null);
  assert.notEqual(socket.readyState, OPEN);

  receive({ t: "chat", id: ME.id, name: "하준", text: "안녕" });
  receive({ t: "init", you: ME.id, n: 1, parts: [], players: [ME] });
  input(window, "keydown", { code: "Enter", key: "Enter" });
  socket.dispatchEvent(new Event("close"));
  // 조용한 연결을 끊긴 것으로 보는 시간보다 길게
  mock.timers.tick(60_000);

  assert.equal(canvases.size, 0);
  assert.deepEqual(calls, []);
});
