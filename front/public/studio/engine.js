// 플레이 화면과 에디터가 함께 쓰는 "엔진" 부분.
//
//  - SceneView: 블록(Part) 목록을 Three.js 장면으로 그린다. 3D 는 원근 카메라, 2D 는 옆에서 보는 직교 카메라.
//  - moveAndCollide: 내 캐릭터 이동·충돌 계산. 로블록스처럼 자기 캐릭터 물리는 각자 브라우저가 계산한다.
//
// 블록은 보이는 모양과 상관없이 회전이 없는 직육면체(AABB)로 보므로 충돌은 "상자끼리 겹치는가"만 보면 된다.
import * as THREE from "three";

import { MAX_LAYER, MAX_SIZE } from "./part-limits.js";

/** 캐릭터 상자의 반 크기 (가로 2, 키 4, 깊이 2). 서버 Room.PLAYER_HALF 와 같아야 한다 */
export const PLAYER_HALF = [1, 2, 1];
export const GRAVITY = 60;
// 처음 속도와 뛰는 힘. 서버 runtime.js 의 DEFAULT_MOVE 와 같아야 한다. 스크립트가 플레이어마다 바꿀 수 있다
export const WALK_SPEED = 16;
export const JUMP_SPEED = 22;
/** 배경색을 고르지 않은 맵의 하늘색. 서버 Place.DEFAULT_SKY_COLOR 와 같아야 한다 */
export const DEFAULT_SKY_COLOR = "#bfe3ff";

// 2D에서 블록의 순서(layer)는 보이는 메시만 z로 밀어서 나타낸다. 직교 카메라라 밀어도 크기와 자리는 그대로고, 깊이 검사, 투명한 블록의
// 정렬, 클릭한 블록 고르기가 모두 z를 보므로 따로 맞출 것이 없다. renderOrder는 불투명한 블록과 투명한 블록 사이에는 듣지 않아 쓰지 않는다.
// 한 칸은 가장 두꺼운 블록(part-limits.js의 MAX_SIZE)의 절반보다 커야 두께와 상관없이 순서가 지켜진다.
const LAYER_GAP = MAX_SIZE / 2 + 100;
/** 2D 카메라의 z. 가장 앞 순서의 가장 두꺼운 블록보다 앞이다. 클릭하는 광선도 여기서 나간다 */
const ORTHO_Z = LAYER_GAP * (MAX_LAYER + 2);
/** 2D 에디터 격자의 z. 가장 뒤 순서의 블록보다 뒤다 */
export const GRID_Z = -LAYER_GAP * (MAX_LAYER + 1);

/** 2D 카메라. 가로세로 범위는 SceneView.resize 가 맞춘다 */
export function createOrthoCamera() {
  // far를 ORTHO_Z의 꼭 두 배로 두지 않는다. z=0이 깊이 0이 되면 OrbitControls의 아주 작은 기울기 오차가 반올림으로 사라지지 않아,
  // 순서가 같은 투명한 블록이 만든 순서가 아니라 높이 순으로 그려진다.
  const far = ORTHO_Z * 2.1;
  const camera = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, far);
  camera.position.set(0, 5, ORTHO_Z);
  return camera;
}

const UNIT_BOX = new THREE.BoxGeometry(1, 1, 1);
export const UNIT_EDGES = new THREE.EdgesGeometry(UNIT_BOX);
/** 상자가 아닌 블록의 모양. 상자처럼 1x1x1 안에 꽉 차게 만들어 size 만큼 늘려 쓴다 */
const UNIT_SHAPES = new Map([
  ["Ball", new THREE.SphereGeometry(0.5, 24, 12)],
  ["Cylinder", new THREE.CylinderGeometry(0.5, 0.5, 1, 24)],
]);
const SHARED_GEOMETRIES = [UNIT_BOX, UNIT_EDGES, ...UNIT_SHAPES.values()];

export class SceneView {
  constructor(
    container,
    { dimension = "3d", background = DEFAULT_SKY_COLOR } = {},
  ) {
    this.container = container;
    this.renderer = new THREE.WebGLRenderer({ antialias: true });
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    this.renderer.shadowMap.enabled = true;
    container.appendChild(this.renderer.domElement);

    this.scene = new THREE.Scene();
    this.scene.background = new THREE.Color(background);
    this.scene.add(new THREE.HemisphereLight("#ffffff", "#667788", 1.6));
    const sun = new THREE.DirectionalLight("#ffffff", 1.6);
    sun.position.set(30, 60, 20);
    this.scene.add(sun);

    this.persp = new THREE.PerspectiveCamera(60, 1, 0.1, 3000);
    this.persp.position.set(30, 30, 40);
    this.persp.lookAt(0, 0, 0);
    this.orthoHeight = 36; // 2D 화면에 보이는 세로 길이(단위)
    this.ortho = createOrthoCamera();

    /** id -> part 데이터 */
    this.parts = new Map();
    /** id -> Mesh */
    this.meshes = new Map();
    /** 지금 쓰고 있는 글자 그림의 픽셀 수 합 */
    this.textPixels = 0;

    this.setDimension(dimension);
    // 화면 크기가 바뀌면 다시 맞춘다. dispose()에서 해제하려고 들고 있는다.
    this.resizeObserver = new ResizeObserver(() => this.resize());
    this.resizeObserver.observe(container);
  }

  get camera() {
    return this.dimension === "2d" ? this.ortho : this.persp;
  }

  setDimension(dimension) {
    this.dimension = dimension === "2d" ? "2d" : "3d";
    for (const part of this.parts.values()) this.placeMesh(part);
    this.resize();
  }

  resize() {
    const w = Math.max(1, this.container.clientWidth);
    const h = Math.max(1, this.container.clientHeight);
    this.renderer.setSize(w, h);
    this.persp.aspect = w / h;
    this.persp.updateProjectionMatrix();
    const halfH = this.orthoHeight / 2;
    const halfW = (halfH * w) / h;
    Object.assign(this.ortho, {
      left: -halfW,
      right: halfW,
      top: halfH,
      bottom: -halfH,
    });
    this.ortho.updateProjectionMatrix();
  }

  /** 블록 추가 또는 갱신. 메시는 1x1x1 모양을 size 만큼 늘려서(scale) 쓴다 */
  upsertPart(part) {
    this.parts.set(part.id, part);
    let mesh = this.meshes.get(part.id);
    if (!mesh) {
      const base = new THREE.MeshStandardMaterial({ roughness: 0.8 });
      mesh = new THREE.Mesh(UNIT_BOX, base);
      mesh.userData.base = base;
      const edges = new THREE.LineSegments(
        UNIT_EDGES,
        new THREE.LineBasicMaterial({
          color: "#000000",
          transparent: true,
          opacity: 0.18,
        }),
      );
      mesh.add(edges);
      mesh.userData.edges = edges;
      mesh.userData.partId = part.id;
      this.scene.add(mesh);
      this.meshes.set(part.id, mesh);
    }
    mesh.geometry = UNIT_SHAPES.get(part.shape) ?? UNIT_BOX;
    mesh.userData.edges.visible = mesh.geometry === UNIT_BOX;
    this.placeMesh(part);
    mesh.scale.set(...part.size);
    const t = part.transparency || 0;
    const base = mesh.userData.base;
    base.color.set(part.color);
    // 불투명한 재질의 셰이더는 opacity 를 무시한다. 투명과 불투명 사이를 오가면 셰이더를 다시 고르게 해야 한다
    if (base.transparent !== t > 0) base.needsUpdate = true;
    base.transparent = t > 0;
    base.opacity = 1 - t;
    base.depthWrite = t < 0.5;
    mesh.visible = t < 1;
    this.applyText(mesh, part);
    return mesh;
  }

  /** 블록의 자리만 옮긴다. 움직이는 블록을 매 프레임 옮길 때 쓴다 */
  movePart(id, position) {
    const part = this.parts.get(id);
    part.position = position;
    this.placeMesh(part);
  }

  /** 메시를 블록의 자리에 둔다. 2D에서는 순서(layer)만큼 z를 민다. 그래서 메시의 z는 블록의 z가 아닐 수 있다 */
  placeMesh({ id, position: [x, y, z], layer = 0 }) {
    const offset = this.dimension === "2d" ? layer * LAYER_GAP : 0;
    this.meshes.get(id).position.set(x, y, z + offset);
  }

  /** 상자에 text 가 있으면 앞(+z)·뒤(-z) 면에 글자 그림을 붙인다. 다른 모양에는 평평한 앞뒷면이 없어 붙이지 않는다. 내용이 바뀔 때만 다시 그린다 */
  applyText(mesh, part) {
    const text = (mesh.geometry === UNIT_BOX && part.text) || "";
    const key = [
      text,
      part.color,
      part.size[0],
      part.size[1],
      part.transparency || 0,
    ].join("|");
    if (mesh.userData.textKey === key) return;
    mesh.userData.textKey = key;
    const base = mesh.userData.base;
    this.removeText(mesh);
    if (!text) {
      mesh.material = base;
      mesh.userData.textScale = null;
      return;
    }
    // 전광판은 글자가 자주 바뀐다. 바뀔 때마다 흐려지지 않게, 블록 크기가 그대로면 처음 정한 해상도를 계속 쓴다
    const sizeKey = `${part.size[0]}|${part.size[1]}`;
    if (!mesh.userData.textScale || mesh.userData.textSizeKey !== sizeKey) {
      mesh.userData.textScale = textScale(this.textPixels);
      mesh.userData.textSizeKey = sizeKey;
    }
    const tm = new THREE.MeshStandardMaterial({
      map: makeTextTexture(
        text,
        part.color,
        part.size[0],
        part.size[1],
        mesh.userData.textScale,
      ),
      roughness: 0.8,
      transparent: base.transparent,
      opacity: base.opacity,
      depthWrite: base.depthWrite,
    });
    mesh.userData.textMat = tm;
    this.textPixels += pixelsOf(tm.map);
    // BoxGeometry 면 순서: +x, -x, +y, -y, +z, -z
    mesh.material = [base, base, base, base, tm, tm];
  }

  /** 블록의 글자 그림을 지우고, 쓰던 만큼 textPixels 에서 뺀다 */
  removeText(mesh) {
    const tm = mesh.userData.textMat;
    if (!tm) return;
    this.textPixels -= pixelsOf(tm.map);
    tm.map.dispose();
    tm.dispose();
    mesh.userData.textMat = null;
  }

  removePart(id) {
    const mesh = this.meshes.get(id);
    if (mesh) {
      this.scene.remove(mesh);
      mesh.userData.base.dispose();
      this.removeText(mesh);
    }
    this.meshes.delete(id);
    this.parts.delete(id);
  }

  clearParts() {
    for (const id of [...this.meshes.keys()]) this.removePart(id);
  }

  /**
   * 화면의 그 자리에 보이는 블록의 id. 없으면 null. 자리는 마우스 이벤트의 clientX, clientY 로 준다. 고르는 규칙은 pickPart 에 있다.
   */
  partAt(clientX, clientY, isTarget) {
    const rect = this.renderer.domElement.getBoundingClientRect();
    const ray = new THREE.Raycaster();
    ray.setFromCamera(
      new THREE.Vector2(
        ((clientX - rect.left) / rect.width) * 2 - 1,
        -((clientY - rect.top) / rect.height) * 2 + 1,
      ),
      this.camera,
    );
    return pickPart(ray, [...this.meshes.values()], isTarget);
  }

  render() {
    this.renderer.render(this.scene, this.camera);
  }

  /**
   * 장면을 다 쓰고 화면에서 내릴 때 부른다. 크기 감시를 멈추고, 만든 3D 객체와 WebGL 화면을 모두 돌려준다.
   * 그러지 않으면 장면을 여러 번 만들었다 지울 때 브라우저의 WebGL 한도에 걸린다.
   */
  dispose() {
    this.resizeObserver.disconnect();
    this.clearParts();
    this.scene.traverse((object) => {
      // 블록이 같이 쓰는 모양은 다음 장면에서도 쓰므로 남긴다.
      if (object.geometry && !SHARED_GEOMETRIES.includes(object.geometry))
        object.geometry.dispose();
      object.skeleton?.dispose();
      const materials = Array.isArray(object.material)
        ? object.material
        : object.material
          ? [object.material]
          : [];
      for (const material of materials) {
        material.map?.dispose();
        material.dispose();
      }
    });
    this.renderer.dispose();
    this.renderer.forceContextLoss();
    this.renderer.domElement.remove();
  }
}

/**
 * 광선이 가장 먼저 닿는 블록의 id. 없으면 null.
 * 앞의 블록이 가리면 뒤의 블록은 나오지 않는다. 안 보이는 블록은 가리지 않는 것으로 보고, isTarget 이 true 면 고를 수 있다.
 */
export function pickPart(ray, meshes, isTarget) {
  const [hit] = ray.intersectObjects(
    meshes.filter((mesh) => mesh.visible || isTarget(mesh.userData.partId)),
    false,
  );
  return hit ? hit.object.userData.partId : null;
}

/** 자기 화면에서 자기 캐릭터가 가장 투명할 때의 값. 아예 안 보이면 조작할 수 없다 */
const MAX_OWN_TRANSPARENCY = 0.7;

/**
 * 서버가 준 투명도를 이 화면에 얼마로 보일지
 * @param isMine 이 화면을 보는 사람의 캐릭터인지
 */
export const shownTransparency = (transparency, isMine) =>
  isMine ? Math.min(MAX_OWN_TRANSPARENCY, transparency) : transparency;

/** 캐릭터 모양: 몸통 상자 + 머리 위 이름표 */
export function createAvatar(name, color) {
  const group = new THREE.Group();
  const body = new THREE.Mesh(
    new THREE.BoxGeometry(
      PLAYER_HALF[0] * 2,
      PLAYER_HALF[1] * 2 - 1.2,
      PLAYER_HALF[2] * 2,
    ),
    new THREE.MeshStandardMaterial({ color, roughness: 0.6 }),
  );
  body.position.y = -0.6;
  const head = new THREE.Mesh(
    new THREE.BoxGeometry(1.2, 1.2, 1.2),
    new THREE.MeshStandardMaterial({ color: "#ffd8a8" }),
  );
  head.position.y = PLAYER_HALF[1] - 0.6;
  const face = new THREE.Mesh(
    new THREE.BoxGeometry(0.8, 0.2, 0.05),
    new THREE.MeshBasicMaterial({ color: "#333333" }),
  );
  face.position.set(0, PLAYER_HALF[1] - 0.5, -0.62); // -z 쪽이 앞
  // 이름표는 커지지 않게, 몸만 따로 묶는다
  const figure = new THREE.Group();
  figure.add(body, head, face);
  group.add(figure);
  group.userData.body = body;
  group.userData.figure = figure;
  group.userData.transparency = 0;
  addAboveHead(group, makeLabel(name), 1.2);
  return group;
}

/** 머리 위로 gap 만큼 띄워 붙인다. 캐릭터의 크기가 바뀌면 setAvatarScale 이 함께 옮긴다 */
function addAboveHead(avatar, sprite, gap) {
  sprite.userData.gap = gap;
  sprite.position.y = PLAYER_HALF[1] * avatar.userData.figure.scale.y + gap;
  avatar.add(sprite);
}

/** 캐릭터의 크기(배)를 바꾼다. 이름표와 말풍선은 크기는 그대로 두고 머리 위로 옮긴다 */
export function setAvatarScale(avatar, scale) {
  avatar.userData.figure.scale.setScalar(scale);
  for (const child of avatar.children)
    if (child.isSprite)
      child.position.y = PLAYER_HALF[1] * scale + child.userData.gap;
}

export function setAvatarColor(avatar, color) {
  avatar.userData.body.material.color.set(color);
}

/** 캐릭터와 이름표, 떠 있는 말풍선을 함께 투명하게 한다. 0이면 보이고 1이면 안 보인다 */
export function setAvatarTransparency(avatar, transparency) {
  avatar.userData.transparency = transparency;
  avatar.visible = transparency < 1;
  avatar.traverse((o) => {
    if (o.material) fadeMaterial(o.material, transparency);
  });
}

function fadeMaterial(material, transparency) {
  material.opacity = 1 - transparency;
  // 이름표와 말풍선은 원래 투명한 그림이라 opacity 만 바꾼다
  if (material.isSpriteMaterial) return;
  const transparent = transparency > 0;
  // 불투명한 재질의 셰이더는 opacity 를 무시한다. 바뀔 때 셰이더를 다시 고르게 해야 한다
  if (material.transparent !== transparent) material.needsUpdate = true;
  material.transparent = transparent;
  material.depthWrite = transparency < 0.5;
}

/**
 * 나간 플레이어의 캐릭터가 쓰던 그래픽 메모리를 돌려준다.
 * 여러 캐릭터가 함께 쓰는 모양(userData.shared)은 남은 사람이 쓰고 있으므로 두고 간다
 */
export function disposeAvatar(avatar) {
  avatar.traverse((o) => {
    if (!o.geometry?.userData.shared) o.geometry?.dispose();
    o.skeleton?.dispose(); // 뼈대는 캐릭터마다 따로 만든다
    o.material?.map?.dispose();
    o.material?.dispose();
  });
}

function makeLabel(text) {
  const canvas = document.createElement("canvas");
  canvas.width = 256;
  canvas.height = 64;
  const ctx = canvas.getContext("2d");
  ctx.font = "bold 30px sans-serif";
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.lineWidth = 6;
  ctx.strokeStyle = "rgba(0,0,0,0.6)";
  ctx.strokeText(text, 128, 32);
  ctx.fillStyle = "#ffffff";
  ctx.fillText(text, 128, 32);
  const sprite = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: new THREE.CanvasTexture(canvas),
      depthTest: false,
    }),
  );
  sprite.scale.set(6, 1.5, 1);
  sprite.renderOrder = 10;
  return sprite;
}

const BUBBLE_FONT = 32; // 말풍선 그림의 글자 크기(px)
const BUBBLE_WIDTH = 480; // 한 줄의 가장 긴 폭(px)
const BUBBLE_LINES = 3;

/** 캐릭터의 머리 위에 말풍선을 띄운다. 캐릭터가 투명하면 말풍선도 그만큼 투명하다 */
export function addBubble(avatar, text) {
  const sprite = createBubble(text);
  fadeMaterial(sprite.material, avatar.userData.transparency);
  addAboveHead(avatar, sprite, 2);
  return sprite;
}

/** 머리 위에 띄울 말풍선. 이름표 바로 위에 놓고, 긴 글은 줄을 바꾼다. 넘치면 "…"로 줄인다 */
function createBubble(text) {
  const canvas = document.createElement("canvas");
  const ctx = canvas.getContext("2d");
  const font = `${BUBBLE_FONT}px -apple-system, "Apple SD Gothic Neo", sans-serif`;
  ctx.font = font;
  const width = (line) => ctx.measureText(line).width;
  const lines = wrapText(text, BUBBLE_LINES, (l) => width(l) <= BUBBLE_WIDTH);

  const pad = 20;
  const lineH = BUBBLE_FONT * 1.3;
  canvas.width = Math.ceil(Math.max(...lines.map(width))) + pad * 2;
  canvas.height = Math.ceil(lineH * lines.length) + pad * 2;
  // 캔버스 크기를 바꾸면 글꼴 설정이 처음으로 돌아간다
  ctx.font = font;
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  ctx.fillStyle = "rgba(255,255,255,0.95)";
  ctx.beginPath();
  ctx.roundRect(0, 0, canvas.width, canvas.height, pad);
  ctx.fill();
  ctx.fillStyle = "#111111";
  lines.forEach((line, i) =>
    ctx.fillText(line, canvas.width / 2, pad + lineH * (i + 0.5)),
  );

  const map = new THREE.CanvasTexture(canvas);
  map.colorSpace = THREE.SRGBColorSpace;
  const sprite = new THREE.Sprite(
    new THREE.SpriteMaterial({ map, depthTest: false }),
  );
  sprite.scale.set(canvas.width / 45, canvas.height / 45, 1);
  sprite.center.set(0.5, 0); // 줄이 늘면 위로 커진다
  sprite.renderOrder = 11;
  return sprite;
}

// 국기나 가족 이모지는 코드 여러 개가 모여 한 글자로 보인다. 눈에 보이는 글자 단위로 나눠야 중간에서 잘리지 않는다.
// Intl.Segmenter가 없는 옛 브라우저에서도 화면은 열리게, 없으면 코드 단위로 나눈다.
const segmenter =
  Intl.Segmenter && new Intl.Segmenter("ko", { granularity: "grapheme" });
const splitChars = (text) =>
  segmenter ? Array.from(segmenter.segment(text), (s) => s.segment) : [...text];

/** 폭에 맞게 줄을 나눈다. 띄어쓰기에서 나누고, 한 단어가 한 줄보다 길면 글자에서 나눈다 */
export function wrapText(text, maxLines, fits) {
  const lines = [];
  let line = "";
  for (const word of text.split(/(?<= )/)) {
    if (line && !fits((line + word).trimEnd())) {
      lines.push(line.trimEnd());
      line = "";
    }
    for (const char of splitChars(word)) {
      if (line && !fits((line + char).trimEnd())) {
        lines.push(line);
        line = "";
      }
      line += char;
    }
  }
  lines.push(line.trimEnd());
  if (lines.length <= maxLines) return lines;

  const last = splitChars(lines[maxLines - 1]);
  while (last.length && !fits(last.join("") + "…")) last.pop();
  return [...lines.slice(0, maxLines - 1), last.join("") + "…"];
}

// 글자 그림은 블록마다 하나씩이라, 글자 블록이 수백 개면 브라우저가 메모리를 GB 단위로 쓴다.
// 그래서 지금까지 만든 그림의 픽셀 수가 이 값을 넘으면, 그다음 그림부터 해상도를 낮춘다.
const FULL_TEXT_PIXELS = 16 * 1024 * 1024; // 512x512 그림 64개
const HALF_TEXT_PIXELS = 24 * 1024 * 1024;

/** 새로 만들 글자 그림의 해상도 배율 */
function textScale(usedPixels) {
  if (usedPixels < FULL_TEXT_PIXELS) return 1;
  return usedPixels < HALF_TEXT_PIXELS ? 1 / 2 : 1 / 4;
}

function pixelsOf(texture) {
  return texture.image.width * texture.image.height;
}

/** 블록 면 비율에 맞춘 캔버스에 글자를 가운데 정렬로 그린다. 배경은 블록 색, 글자색은 밝기에 따라 흑/백 */
function makeTextTexture(text, bg, w, h, scale) {
  const W = 512;
  const H = Math.max(48, Math.min(1024, Math.round((W * h) / w)));
  const canvas = document.createElement("canvas");
  canvas.width = W * scale;
  canvas.height = Math.round(H * scale);
  const ctx = canvas.getContext("2d");
  ctx.scale(scale, scale);
  ctx.fillStyle = bg;
  ctx.fillRect(0, 0, W, H);
  const c = new THREE.Color(bg);
  ctx.fillStyle =
    0.299 * c.r + 0.587 * c.g + 0.114 * c.b > 0.55 ? "#111111" : "#ffffff";
  const lines = text.split("\n");
  const font = (px) =>
    `bold ${px}px -apple-system, "Apple SD Gothic Neo", sans-serif`;
  // 글자 폭은 크기에 비례하므로 한 번만 재서 계산한다. 크기를 바꿔 가며 재면 블록이 많을 때 몇십 초가 걸린다
  ctx.font = font(100);
  const widest = Math.max(1, ...lines.map((l) => ctx.measureText(l).width));
  const byHeight = H / (lines.length * 1.3);
  // 폭에 맞추느라 10px보다 작아지지는 않게 한다. 줄이 많을 때는 더 작아져도 모두 넣는다
  const byWidth = Math.max(10, (100 * W * 0.92) / widest);
  const size = Math.floor(Math.min(byHeight, byWidth));
  ctx.font = font(size);
  ctx.textAlign = "center";
  ctx.textBaseline = "middle";
  const lineH = size * 1.25;
  const top = H / 2 - (lineH * (lines.length - 1)) / 2;
  lines.forEach((l, i) => ctx.fillText(l, W / 2, top + i * lineH));
  const tex = new THREE.CanvasTexture(canvas);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.anisotropy = 4;
  return tex;
}

/** 중심이 c 이고 반 크기가 half 인 캐릭터가 블록과 겹치는지 */
export function overlaps(c, part, half = PLAYER_HALF) {
  for (let i = 0; i < 3; i++) {
    if (Math.abs(c[i] - part.position[i]) >= half[i] + part.size[i] / 2)
      return false;
  }
  return true;
}

/**
 * 캐릭터를 vel 만큼 움직이고 블록과 부딪히면 멈춘다.
 * 축(x → z → y)마다 따로 움직이고, 겹치면 그 축에서만 밀어낸다. 빠를 때 블록을 뚫지 않게 0.4 단위씩 나눠 움직인다.
 * @param {readonly number[]} half 캐릭터 상자의 반 크기. 스크립트가 캐릭터의 크기를 바꾸면 달라진다
 * @returns {boolean} 땅에 서 있는지
 */
export function moveAndCollide(pos, vel, dt, parts, lockZ, half = PLAYER_HALF) {
  const solids = parts.filter((p) => p.canCollide !== false);
  const delta = [vel[0] * dt, vel[1] * dt, lockZ ? 0 : vel[2] * dt];
  const steps = Math.max(1, Math.ceil(Math.max(...delta.map(Math.abs)) / 0.4));
  let grounded = false;
  for (let s = 0; s < steps; s++) {
    for (const axis of [0, 2, 1]) {
      const d = delta[axis] / steps;
      if (d === 0) continue;
      pos[axis] += d;
      for (const p of solids) {
        if (!overlaps(pos, p, half)) continue;
        const sign = Math.sign(d);
        pos[axis] =
          p.position[axis] - sign * (p.size[axis] / 2 + half[axis] + 1e-4);
        if (axis === 1) {
          if (d < 0) grounded = true;
          vel[1] = 0;
        }
      }
    }
  }
  // 움직이는 발판이 캐릭터를 파고들었으면 위로 올려준다
  for (const p of solids) {
    if (overlaps(pos, p, half) && pos[1] > p.position[1]) {
      pos[1] = p.position[1] + p.size[1] / 2 + half[1] + 1e-4;
      vel[1] = Math.max(vel[1], 0);
      grounded = true;
    }
  }
  if (lockZ) pos[2] = 0;
  return grounded;
}
