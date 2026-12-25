// 플레이 화면과 에디터가 함께 쓰는 "엔진" 부분.
// 블록(Part) 목록을 Three.js 장면으로 그린다. 3D 는 원근 카메라, 2D 는 옆에서 보는 직교 카메라.
// 캐릭터의 모습은 avatar.js, 충돌 계산은 physics.js 에 있다.
import * as THREE from "three";

import { MAX_LAYER, MAX_SIZE } from "./part-limits.js";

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

/** 3D 조명. 해가 위와 옆에서 비춰서 면마다 밝기가 다르다 */
function createLights3d() {
  const sun = new THREE.DirectionalLight("#ffffff", 1.6);
  sun.position.set(30, 60, 20);
  return new THREE.Group().add(
    new THREE.HemisphereLight("#ffffff", "#667788", 1.6),
    sun,
  );
}

/**
 * 2D 조명. 화면을 보는 앞면이 고른 색 그대로 보이게 한다.
 * HemisphereLight 는 빛이 오는 쪽을 보는 면에 sky 색을, 반대쪽 면에 ground 색을 준다. 빛의 방향에 z가 없으면 앞면은 늘 둘의
 * 가운데가 되므로, 그 밝기가 1이 되게 맞춘다(three 에서는 세기 π가 1이다). 공과 원기둥은 오른쪽 위가 밝아 입체로 보인다.
 */
export function createLights2d() {
  const sky = new THREE.Color(1, 1, 1);
  const ground = new THREE.Color(0.5, 0.5, 0.5);
  const light = new THREE.HemisphereLight(
    sky,
    ground,
    Math.PI / ((sky.r + ground.r) / 2),
  );
  light.position.set(1, 2, 0);
  return light;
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
    /** 화면 방식마다 따로 쓰는 조명. setDimension 이 하나만 켠다 */
    this.lights = { "2d": createLights2d(), "3d": createLights3d() };
    this.scene.add(this.lights["2d"], this.lights["3d"]);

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
    this.lights["2d"].visible = this.dimension === "2d";
    this.lights["3d"].visible = this.dimension === "3d";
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

// 글자 그림 한 장의 픽셀 수와 한 변의 길이. 폭이 512면 세로가 가로의 두 배일 때까지 이 안에 든다
const TEXT_PIXELS = 512 * 1024;
const TEXT_MAX_SIDE = 2048;

/**
 * 글자 그림의 폭과 높이. 비율이 블록 면과 다르면 면에 붙일 때 글자가 찌그러지므로, 길쭉한 블록에서도 비율을 지킨다.
 * 평범한 블록은 폭을 512로 한다.
 */
export function textCanvasSize(w, h) {
  const ratio = h / w;
  // 길쭉하면 폭 512로는 그림이 너무 커지고, 납작하면 높이가 모자라 글자가 흐려진다
  const height = Math.max(
    48,
    Math.min(512 * ratio, Math.sqrt(TEXT_PIXELS * ratio)),
  );
  const shrink = Math.min(1, TEXT_MAX_SIDE / Math.max(height, height / ratio));
  return [height / ratio, height].map((v) =>
    Math.max(1, Math.round(v * shrink)),
  );
}

/**
 * 글자 그림(W x H)에 그릴 글자 크기(px). 좁은 블록은 폭이 수십 px 뿐이라 정수로 내리면 눈에 띄게 작아져 소수를 그대로 쓴다.
 * @param widest 100px 로 썼을 때 가장 긴 줄의 폭
 */
export function textSize(W, H, lineCount, widest) {
  const byHeight = H / (lineCount * 1.3);
  // 폭에 맞추느라 폭의 1/50보다 작아지지는 않게 한다. 줄이 많을 때는 더 작아져도 모두 넣는다
  const byWidth = Math.max(W / 50, (100 * W * 0.92) / widest);
  return Math.max(1, Math.min(byHeight, byWidth));
}

/** 블록 면 비율에 맞춘 캔버스에 글자를 가운데 정렬로 그린다. 배경은 블록 색, 글자색은 밝기에 따라 흑/백 */
function makeTextTexture(text, bg, w, h, scale) {
  const [W, H] = textCanvasSize(w, h);
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(W * scale));
  canvas.height = Math.max(1, Math.round(H * scale));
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
  const size = textSize(W, H, lines.length, widest);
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
