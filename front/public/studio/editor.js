// 웹 에디터 (로블록스 Studio 에 해당).
//
//  - 가운데: 3D/2D 뷰. 블록 클릭으로 선택, 기즈모(화살표)로 이동·크기 조절
//  - 왼쪽: 탐색기(블록 목록 + 서버 스크립트), 오른쪽: 속성 패널, 아래: 스크립트 편집기
//  - 저장 = 초안 저장, 발행 = 초안을 공개 버전으로 복사. 테스트 플레이 = 저장하고 /play/게임번호?draft=1 로 이동
//
// 에디터는 렌더링을 engine.js 의 SceneView 와 함께 쓴다. 그래서 에디터에서 보이는 모습 = 플레이 화면 모습.
import * as THREE from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import { TransformControls } from "three/addons/controls/TransformControls.js";

import { align, spread } from "./align.js";
import * as api from "./api.js";
import {
  MAX_PARTS,
  PARTS_TYPE,
  copyInRow,
  hasOverlap,
  isRowHidden,
  placeParts,
  readParts,
} from "./clipboard.js";
import { mountCodeEditor } from "./code-editor.js";
import { DraftBackup } from "./draft-backup.js";
import { DraftSaver } from "./draft-saver.js";
import { DEFAULT_SKY_COLOR, GRID_Z, SceneView, UNIT_EDGES } from "./engine.js";
import { focus2d, focus3d } from "./focus-view.js";
import { MapHistory } from "./history.js";
import {
  centerOf,
  copyDistance,
  hasBlock,
  hasLocked,
  moveAll,
  setField,
  sharedValue,
} from "./multi-edit.js";
import {
  dragDelta,
  dragSizeByAxis,
  dragSizeEvenly,
  nudgeDelta,
  readStep,
} from "./nudge.js";
import { filterByName, filterNote, selectAllTargets } from "./part-filter.js";
import { clampPosition } from "./part-limits.js";
import { mountProducts } from "./products.js";
import { mountScriptErrors } from "./script-errors.js";
import {
  getScripts,
  openFromAddress,
  openScripts,
  renderScriptError,
  replaceScripts,
} from "./script-files.js";
import { mountTestData } from "./test-data.js";
import { mountVersions } from "./versions.js";

const $ = (id) => document.getElementById(id);

let view, orbit, gizmo, grid;
let dimension = "3d";
let skyColor;
let selected = new Set(); // 고른 블록의 id
const pivot = new THREE.Object3D(); // 여러 개를 골랐을 때 이동 손잡이를 붙이는, 보이지 않는 점
let drag = null; // 손잡이를 끌기 시작한 때의 자리와 크기, 그동안 블록들을 옮긴 거리
let gizmoMode = "translate";
// 블록을 옮기고 키우는 간격. 게임 데이터가 아니라 이 브라우저에만 기억한다
const STEP_KEY = "studioStep";
let step = readStep(null);
try {
  step = readStep(localStorage.getItem(STEP_KEY));
} catch {
  /* 저장소를 못 쓰면 기본값을 쓴다 */
}
let dirty = false;
let backupTimer = null; // 편집을 보관할 예약
let edits = 0; // 고친 횟수. 저장하는 동안 또 고쳤는지 알아내는 데 쓴다

function newId() {
  // 많은 블록을 한꺼번에 복제하면 같은 번호가 나올 수 있다
  for (;;) {
    const id =
      "p" + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
    if (!view.parts.has(id)) return id;
  }
}
const selectedParts = () => [...selected].map((id) => view.parts.get(id));
const treeFilter = $("tree-filter");
/** 탐색기에 보이는 블록. 이름으로 거르는 중이면 일부만이다 */
const partsInTree = () => filterByName(view.parts.values(), treeFilter.value);

// ---------------------------------------------------------------- 불러오기
const loaded = api.hasGameId
  ? await api.getDraft()
  : { error: { resultCode: "404-1", msg: "주소에 게임 번호가 없습니다." } };
if (loaded.error) {
  $("blocked-msg").textContent = loaded.error.msg;
  $("blocked-login").hidden = !loaded.error.resultCode.startsWith("401");
  $("blocked").hidden = false;
  throw new Error("에디터를 열 수 없음: " + loaded.error.resultCode);
}
const { game, place } = loaded.data;
const backup = new DraftBackup(game.id);
dimension = place.dimension;
showInfo(loaded.data);
openScripts(place, markDirty);
mountCodeEditor($("script")); // 기다리지 않는다. 늦게 떠도 맵은 먼저 편집할 수 있게
$("dimension").value = dimension;
document.title = game.title + " - 에디터";

view = new SceneView($("viewport"), { dimension });
showSky(place.skyColor);
for (const p of place.parts) upsert(p);
let mapHistory = new MapHistory(dimension, view.parts.values(), skyColor);
setupControls();
renderTree();
setStatus(
  game.publishedVersion > 0
    ? `${game.status === "DRAFT" ? "공개 내림" : "공개"} v${game.publishedVersion}`
    : "아직 발행 안 됨",
);
showScriptError(loaded.data.scriptError);
mountProducts();
if (game.publishedVersion > 0) showPublished(game.publishedVersion);

(function loop() {
  orbit.update();
  view.render();
  requestAnimationFrame(loop);
})();
openFromAddress();

/** 맵과 스크립트가 아닌 것: 이름, 설명, 허용 도메인 */
function showInfo({ game, allowedHosts }) {
  $("title").value = game.title;
  $("description").value = game.description || "";
  $("hosts").value = allowedHosts.join("\n");
}

/** 백엔드가 아직 옛 버전이거나 예전에 보관한 편집이면 배경색이 없다 */
function showSky(color = DEFAULT_SKY_COLOR) {
  skyColor = $("sky-color").value = color;
  view.scene.background.set(color);
}

/** 발행한 뒤에만 쓰는 칸들 */
function showPublished(version) {
  mountScriptErrors(version);
  mountVersions(version, loadVersion);
}

let loads = 0; // 예전 버전을 불러온 횟수. 저장하는 동안 불러왔는지 알려고 센다

/** 예전에 발행한 버전으로 편집 화면을 바꾼다. 저장하기 전에는 서버의 초안이 그대로다. 테스트 플레이와 발행도 먼저 저장한다 */
function loadVersion(version, data) {
  if (
    !confirm(
      `v${version}을(를) 불러올까요?\n` +
        "이름, 설명, 허용 도메인, 맵, 스크립트가 모두 그때 내용으로 바뀝니다. 비밀키, 저장값, 상품은 바뀌지 않습니다.\n" +
        (dirty ? "저장하지 않은 내용은 바로 사라집니다.\n" : "") +
        "\n불러온 뒤 저장, 테스트 플레이, 발행 중 하나를 하면 지금 초안이 이 내용으로 바뀌고 되돌릴 수 없습니다. " +
        "그 전에 새로고침하고 편집을 버리면 마지막으로 저장한 초안으로 돌아옵니다.",
    )
  )
    return;
  replaceContent(data);
  setStatus(`v${version} 불러옴 (저장 안 됨)`);
}

/** 편집 화면의 내용을 통째로 바꾼다. 서버의 초안은 그대로다 */
function replaceContent(data) {
  loads++;
  showInfo(data);
  replaceScripts(data.place);
  select([]);
  view.clearParts();
  for (const part of data.place.parts) upsert(part);
  showSky(data.place.skyColor);
  if (data.place.dimension !== dimension) {
    dimension = $("dimension").value = data.place.dimension;
    view.setDimension(dimension);
    setupControls();
  }
  // 되돌리기로 맵만 옛 모습이 되어 스크립트와 어긋나지 않게 기록을 새로 시작한다
  mapHistory = new MapHistory(dimension, view.parts.values(), skyColor);
  updateHistoryButtons();
  renderTree();
  showScriptError(data.scriptError);
  markDirty();
}

// ---------------------------------------------------------------- 장면 / 카메라 / 기즈모
/** 에디터에서는 완전히 투명한 블록도 흐릿하게 보여서 선택할 수 있게 한다 */
function upsert(part) {
  const mesh = view.upsertPart(part);
  if ((part.transparency || 0) >= 1) {
    mesh.visible = true;
    mesh.userData.base.transparent = true;
    mesh.userData.base.opacity = 0.15;
  }
  return mesh;
}

function setupControls() {
  const dom = view.renderer.domElement;
  const is2d = dimension === "2d";
  if (orbit) orbit.dispose();
  if (gizmo) {
    gizmo.detach();
    view.scene.remove(gizmo.getHelper());
    gizmo.dispose();
  }
  if (grid) view.scene.remove(grid);

  orbit = new OrbitControls(view.camera, dom);
  if (is2d) {
    // 2D: 회전 없이 옆에서만. 드래그 = 화면 이동, 휠 = 줌
    orbit.enableRotate = false;
    orbit.screenSpacePanning = true;
    orbit.mouseButtons = {
      LEFT: THREE.MOUSE.PAN,
      MIDDLE: THREE.MOUSE.DOLLY,
      RIGHT: THREE.MOUSE.PAN,
    };
    view.ortho.position.set(0, 5, view.ortho.position.z);
    orbit.target.set(0, 5, 0);
  } else {
    // 3D: 왼쪽 드래그 = 회전, 오른쪽 드래그 = 이동, 휠 = 줌
    view.persp.position.set(30, 30, 40);
    orbit.target.set(0, 0, -10);
  }

  gizmo = new TransformControls(view.camera, dom);
  gizmo.showZ = !is2d;
  gizmo.addEventListener("dragging-changed", (e) => {
    orbit.enabled = !e.value;
    if (e.value) {
      const { position, scale } = gizmo.object;
      drag = {
        position: position.toArray(),
        size: scale.toArray(),
        moved: [0, 0, 0],
      };
    } else recordEdit(); // 끄는 동안이 아니라 손을 뗄 때 한 번만 기록한다
  });
  gizmo.addEventListener("objectChange", onGizmoChange);
  view.scene.add(gizmo.getHelper());

  grid = new THREE.GridHelper(200, 100, "#7f8c8d", "#b2bec3");
  if (is2d) {
    grid.rotation.x = Math.PI / 2;
    grid.position.z = GRID_Z; // 순서가 0보다 낮은 블록도 격자에 가리지 않게
  }
  view.scene.add(grid);

  view.scene.add(pivot);
  attachGizmo();
}

/** 고른 블록이 모두 화면 가운데에 보이게 카메라를 옮긴다 */
function focusSelected() {
  if (!selected.size) return;
  const parts = selectedParts();
  const { camera } = view;
  if (dimension === "2d") {
    const { x, y, zoom } = focus2d(parts, {
      width: camera.right - camera.left,
      height: camera.top - camera.bottom,
    });
    camera.position.set(x, y, camera.position.z);
    orbit.target.set(x, y, orbit.target.z);
    camera.zoom = zoom;
    camera.updateProjectionMatrix();
  } else {
    const forward = camera.getWorldDirection(new THREE.Vector3()).toArray();
    const { target, position } = focus3d(parts, forward, camera);
    camera.position.set(...position);
    orbit.target.set(...target);
  }
}

/** 하나면 블록에 직접, 여러 개면 한가운데에 손잡이를 붙인다. 여러 개의 크기는 속성 칸에서만 바꿔서 이동만 된다 */
function attachGizmo() {
  const isMany = selected.size > 1;
  const mode = isMany ? "translate" : gizmoMode;
  gizmo.setMode(mode);
  $("mode-move").classList.toggle("on", mode === "translate");
  $("mode-scale").classList.toggle("on", mode === "scale");
  $("mode-scale").disabled = isMany;
  if (hasLocked(selectedParts())) gizmo.detach();
  else if (isMany) {
    pivot.position.set(...centerOf(selectedParts()));
    gizmo.attach(pivot);
  } else if (selected.size) gizmo.attach(view.meshes.get([...selected][0]));
  else gizmo.detach();
}

/**
 * 크기 손잡이를 끌었을 때의 크기.
 * three.js 는 블록 중심에서 누른 곳까지의 거리로 나눈 비율을 준다. 중심 가까이를 누르면 조금만 끌어도 수십 배가 되어 끈 거리로 직접 구한다
 */
function draggedSize() {
  const { axis, pointStart, pointEnd } = gizmo;
  if (axis !== "XYZ")
    return dragSizeByAxis(
      drag.size,
      axis,
      pointStart.toArray(),
      pointEnd.toArray(),
      step,
    );
  // 가운데는 모든 변을 함께 바꾼다. 화면에서 오른쪽이나 위로 끌면 커지고, 왼쪽이나 아래로 끌면 작아진다
  const moved = pointEnd.clone().sub(pointStart);
  const [right, up] = [0, 1].map((column) =>
    new THREE.Vector3().setFromMatrixColumn(view.camera.matrixWorld, column),
  );
  return dragSizeEvenly(drag.size, moved.dot(right) + moved.dot(up), step);
}

/** 기즈모로 끌 때: 끌기 시작한 때부터 간격만큼씩 블록 데이터를 옮기거나 키운다 */
function onGizmoChange() {
  const parts = selectedParts();
  const { object } = gizmo;
  if (!parts.length || !object) return;
  if (gizmo.mode === "scale") {
    parts[0].size = draggedSize();
  } else {
    const delta = dragDelta(drag.position, object.position.toArray(), step);
    if (dimension === "2d") delta[2] = 0;
    // 맵의 범위에 닿으면 끈 만큼 다 가지 못한다
    const moved = moveAll(
      parts,
      delta.map((v, axis) => v - drag.moved[axis]),
    );
    drag.moved = drag.moved.map((v, axis) => v + moved[axis]);
    // 손잡이도 블록이 있는 자리에 둔다
    object.position.set(
      ...drag.position.map((v, axis) => v + drag.moved[axis]),
    );
  }
  for (const part of parts) upsert(part);
  if (parts.length === 1) fillPlacement(parts[0]);
  markDirty();
}

/** 화살표 키로 옮기기. 입력 칸에 있을 때는 하지 않는다. "＋ 블록" 을 누르고 바로 옮길 수 있게 버튼은 괜찮다 */
function nudge(e) {
  if (e.ctrlKey || e.metaKey || e.altKey) return;
  const focused = document.activeElement;
  const isButton = focused.matches("button.btn");
  if (focused !== document.body && !isButton) return;
  if (!selected.size || !canEditMap()) return;
  const right = new THREE.Vector3().setFromMatrixColumn(
    view.camera.matrixWorld,
    0,
  );
  const delta = nudgeDelta(e.key, {
    dimension,
    right: right.toArray(),
    step,
    isBig: e.shiftKey,
  });
  if (!delta) return;
  e.preventDefault(); // 방금 클릭한 탐색기나 속성 칸이 함께 스크롤되지 않게
  const parts = selectedParts();
  if (hasLocked(parts)) return warnLocked("옮기지");
  moveAll(parts, delta);
  for (const part of parts) upsert(part);
  attachGizmo(); // 여러 개일 때 손잡이도 따라가게
  if (parts.length === 1) fillPlacement(parts[0]);
  markDirty();
  recordEdit(`${[...selected]}.nudge`); // 이어서 누르면 한 단계로 묶는다
}

function warnLocked(action) {
  setStatus(
    (dirty ? "저장 안 됨 · " : "") +
      `${action} 못함: 고른 블록 중에 잠긴 것이 있습니다`,
    "error",
  );
}

// 클릭으로 선택 (드래그로 카메라를 돌린 경우는 제외)
let downAt = null;
view.renderer.domElement.addEventListener("pointerdown", (e) => {
  downAt = [e.clientX, e.clientY];
});
view.renderer.domElement.addEventListener("pointerup", (e) => {
  if (!downAt || Math.hypot(e.clientX - downAt[0], e.clientY - downAt[1]) > 4)
    return;
  if (gizmo.dragging || gizmo.axis) return; // 기즈모 손잡이를 누른 것
  const rect = view.renderer.domElement.getBoundingClientRect();
  const ndc = new THREE.Vector2(
    ((e.clientX - rect.left) / rect.width) * 2 - 1,
    -((e.clientY - rect.top) / rect.height) * 2 + 1,
  );
  const ray = new THREE.Raycaster();
  ray.setFromCamera(ndc, view.camera);
  // 잠긴 블록은 없는 것처럼 지나쳐 뒤의 블록을 고른다
  const targets = [...view.meshes.values()].filter(
    (mesh) => !view.parts.get(mesh.userData.partId).locked,
  );
  const hit = ray.intersectObjects(targets, false)[0];
  if (hit) pick(hit.object.userData.partId, e);
  else if (!e.shiftKey) select([]);
});

// ---------------------------------------------------------------- 선택 / 탐색기 / 속성
function select(ids) {
  selected = new Set(ids);
  attachGizmo();
  renderOutlines();
  showProps();
  renderTree();
}

/** 그냥 클릭하면 그 블록만, Shift 를 누르고 클릭하면 고른 것에 더하거나 뺀다 */
function pick(id, { shiftKey }) {
  // 탐색기를 클릭해도 골라 둔 글자는 풀리지 않는다. 남아 있으면 Ctrl+C 가 블록이 아니라 그 글자를 복사한다
  getSelection().removeAllRanges();
  if (!shiftKey) return select([id]);
  const next = new Set(selected);
  if (!next.delete(id)) next.add(id);
  select(next);
}

const outlineMaterial = new THREE.LineBasicMaterial({
  color: "#ff9500",
  depthTest: false, // 다른 블록에 가려도 보이게
  transparent: true, // 불투명한 블록을 다 그린 뒤에 그려지게
});
let outlines = [];

/** 여러 개를 골랐을 때는 손잡이가 하나뿐이고 잠긴 블록에는 손잡이가 없어서, 고른 블록마다 테두리를 그려 보여 준다 */
function renderOutlines() {
  for (const outline of outlines) outline.removeFromParent();
  outlines = [];
  if (selected.size < 2 && !hasLocked(selectedParts())) return;
  for (const id of selected) {
    const mesh = view.meshes.get(id);
    const outline = new THREE.LineSegments(UNIT_EDGES, outlineMaterial);
    outline.renderOrder = 1;
    mesh.add(outline); // 블록에 붙여 두면 옮길 때 따라간다
    outlines.push(outline);
  }
}

function renderTree() {
  const ul = $("tree");
  ul.replaceChildren();
  const parts = partsInTree();
  // 블록이 하나도 없는 맵에서는 거르지 않아도 목록이 비어 있다
  const note = treeFilter.value.trim() ? filterNote(parts, selected) : "";
  $("tree-note").textContent = note;
  $("tree-note").hidden = !note;
  for (const part of parts) {
    const li = document.createElement("li");
    li.className = "tree-item" + (selected.has(part.id) ? " selected" : "");
    li.textContent =
      (part.kind === "Spawn" ? "🚩 " : "🟫 ") +
      part.name +
      (part.locked ? " 🔒" : "");
    li.onclick = (e) => pick(part.id, e);
    ul.appendChild(li);
  }
}

treeFilter.addEventListener("input", renderTree);
treeFilter.addEventListener("keydown", (e) => {
  if (e.key !== "Escape") return;
  const clear = () => {
    treeFilter.value = "";
    renderTree();
  };
  // 한글은 마지막 글자가 늘 조합 중이다. 지운 뒤에 입력기가 그 글자를 다시 넣을 수 있어 조합이 끝나면 한 번 더 지운다
  if (e.isComposing)
    treeFilter.addEventListener("compositionend", clear, { once: true });
  clear();
});

const form = $("props");
const alignButtons = $("props-align").querySelectorAll("button");
const rowForm = $("row-form");
const MIXED = "여러 값";
// 색 칸은 비워 둘 수 없다. 고를 일이 없는 색으로 두어야, 고른 블록 중 하나의 색으로 모두 맞출 때도 바뀐 것으로 알아챈다
const MIXED_COLOR = "#fefeff";
const TEXT_PLACEHOLDER = form.text.placeholder;
let shownParts = []; // 속성 칸에 마지막으로 보여 준 때의 블록들

function showProps() {
  const parts = selectedParts();
  $("props").hidden = !parts.length;
  $("props-empty").hidden = !!parts.length;
  shownParts = structuredClone(parts);
  if (!parts.length) return;

  const isMany = parts.length > 1;
  $("props-many").hidden = !isMany;
  $("props-count").textContent = parts.length;
  form.px.closest("fieldset").hidden = isMany;
  if (isMany) fillSize(parts);
  else fillPlacement(parts[0]);
  const isLocked = hasLocked(parts);
  form.px.closest("fieldset").disabled = isLocked;
  form.sx.closest("fieldset").disabled = isLocked;
  $("props-locked").hidden = !isLocked;
  $("props-align").hidden = !isMany;
  $("props-align").disabled = isLocked;
  for (const button of alignButtons)
    button.disabled =
      (button.dataset.axis === "2" && dimension === "2d") ||
      (button.value === "spread" && parts.length < 3);

  const name = sharedValue(parts, (p) => p.name);
  form.name.value = name ?? "";
  form.name.placeholder = name === null ? MIXED : "";
  form.kind.value = sharedValue(parts, (p) => p.kind || "Part") ?? ""; // 없는 값을 넣으면 빈칸이 된다
  form.shape.value = sharedValue(parts, (p) => p.shape || "Block") ?? "";
  const color = sharedValue(parts, (p) => p.color);
  form.color.value = color ?? MIXED_COLOR;
  $("props-color-mixed").hidden = color !== null;
  const transparency = sharedValue(parts, (p) => p.transparency || 0);
  form.transparency.value = transparency ?? "";
  form.transparency.placeholder = transparency === null ? MIXED : "";
  form.layer.closest("label").hidden = dimension !== "2d"; // 3D에서는 쓰지 않는다
  const layer = sharedValue(parts, (p) => p.layer || 0);
  form.layer.value = layer ?? "";
  form.layer.placeholder = layer === null ? MIXED : "";
  const canCollide = sharedValue(parts, (p) => p.canCollide !== false);
  form.canCollide.checked = canCollide === true;
  form.canCollide.indeterminate = canCollide === null;
  const locked = sharedValue(parts, (p) => !!p.locked);
  form.locked.checked = locked === true;
  form.locked.indeterminate = locked === null;
  const text = sharedValue(parts, (p) => p.text || "");
  form.text.value = text ?? "";
  form.text.disabled = !hasBlock(parts); // 글자는 상자에만 보인다
  form.text.placeholder = form.text.disabled
    ? "상자 모양에만 보입니다"
    : text === null
      ? MIXED
      : TEXT_PLACEHOLDER;
}

function fillPlacement(p) {
  ["px", "py", "pz"].forEach((k, i) => {
    form[k].value = p.position[i];
  });
  fillSize([p]);
  form.pz.disabled = dimension === "2d";
}

function fillSize(parts) {
  ["sx", "sy", "sz"].forEach((k, i) => {
    const size = sharedValue(parts, (p) => p.size[i]);
    form[k].value = size ?? "";
    form[k].placeholder = size === null ? MIXED : "";
  });
}

form.addEventListener("input", (e) => {
  const { name, type, value, checked } = e.target;
  const parts = selectedParts();
  setField(parts, name, type === "checkbox" ? checked : value, shownParts);
  for (const part of parts) upsert(part);
  // 여러 개의 크기를 바꾸면 한가운데도 바뀌므로 손잡이를 다시 맞춘다
  if (name === "locked" || parts.length > 1) attachGizmo();
  if (name === "locked") renderOutlines();
  renderTree();
  markDirty();
  $("undo").disabled = false; // 아직 기록 전이지만 바로 되돌리기를 누를 수 있게
});
// 글자를 칠 때마다가 아니라 칸을 벗어나거나 값을 정했을 때 한 번만 기록한다
form.addEventListener("change", (e) => {
  // 숫자 칸은 화살표 키 한 번마다 change 가 온다. 이어서 바꾸면 한 단계로 묶는다
  recordEdit(
    e.target.type === "number" ? `${[...selected]}.${e.target.name}` : null,
  );
  showProps(); // 고친 칸은 이제 모든 블록이 같은 값이다. "여러 값" 표시를 지운다
});
form.addEventListener("submit", (e) => e.preventDefault());
// "여러 값"인 숫자 칸에서 화살표를 누르면 브라우저가 빈칸을 0으로 보고 모두 가장 작은 값으로 바꾼다
form.addEventListener("keydown", (e) => {
  const isArrow = e.key === "ArrowUp" || e.key === "ArrowDown";
  if (isArrow && e.target.matches("input[type=number]:placeholder-shown"))
    e.preventDefault();
});

/** 고른 블록들을 한 줄로 맞추거나 같은 간격으로 벌린다. how 는 editor.html 의 #props-align 버튼의 값 */
function arrange(axis, how) {
  if (!canEditMap()) return;
  const parts = selectedParts();
  if (hasLocked(parts)) return warnLocked("옮기지");
  const isMoved =
    how === "spread" ? spread(parts, axis) : align(parts, axis, how);
  if (!isMoved) return;
  for (const part of parts) upsert(part);
  attachGizmo(); // 손잡이도 새 가운데로 따라가게
  markDirty();
  recordEdit();
}
for (const button of alignButtons)
  button.onclick = () => arrange(Number(button.dataset.axis), button.value);

// 블록의 색 칸처럼 고르는 동안 바로 보여 주고, 다 골랐을 때 한 번만 기록한다
$("sky-color").addEventListener("input", (e) => {
  showSky(e.target.value);
  markDirty();
  $("undo").disabled = false;
});
$("sky-color").addEventListener("change", () => recordEdit());

// ---------------------------------------------------------------- 툴바
function addPart(kind) {
  const t = orbit.target;
  const is2d = dimension === "2d";
  const part = {
    id: newId(),
    name: kind === "Spawn" ? "SpawnLocation" : "Part",
    kind,
    // 화면은 맵의 범위 밖으로도 옮길 수 있다
    position: (is2d
      ? [Math.round(t.x), Math.round(t.y), 0]
      : [Math.round(t.x), 0.5, Math.round(t.z)]
    ).map(clampPosition),
    size: kind === "Spawn" ? [6, 0.5, is2d ? 4 : 6] : [4, 1, is2d ? 6 : 4],
    color: kind === "Spawn" ? "#dfe6e9" : "#a3a3a3",
    transparency: 0,
    canCollide: true,
  };
  upsert(part);
  select([part.id]);
  markDirty();
  recordEdit();
}

/** 고른 순서가 아니라 탐색기에 보이는 순서 */
const partsToCopy = () =>
  [...view.parts.values()].filter((p) => selected.has(p.id));

function addCopies(copies) {
  for (const copy of copies) {
    copy.id = newId();
    upsert(copy);
  }
  select(copies.map((copy) => copy.id));
  markDirty();
  recordEdit();
}

/** 맵에 count 개를 더 놓을 수 없으면 이유, 있으면 null */
function overLimit(count) {
  const total = view.parts.size + count;
  return total > MAX_PARTS
    ? `블록은 ${MAX_PARTS}개까지 놓을 수 있는데 ${total}개가 됩니다`
    : null;
}

/**
 * 고른 블록을 distance 만큼씩 옮기며 count 번 복제한다.
 * @param canHide 다른 블록과 자리도 크기도 똑같아도 만들지
 * @returns 하지 못하면 이유, 했으면 null
 */
function copySelected(count, distance, { canHide }) {
  const parts = partsToCopy();
  const error = overLimit(parts.length * count);
  if (error) return error;
  const copies = copyInRow(parts, count, distance);
  if (!copies) return "맵의 범위를 넘는 블록이 생깁니다";
  if (!canHide && isRowHidden(copies, parts.length, view.parts.values()))
    return "다른 블록과 똑같은 자리에 겹치는 블록이 생깁니다. 거리를 바꿔 주세요";
  addCopies(copies);
  return null;
}

function duplicate() {
  if (!selected.size || gizmo.dragging) return;
  const error = copySelected(1, [copyDistance(partsToCopy()), 0, 0], {
    canHide: true, // 같은 블록을 골라 두 번 복제할 수 있다
  });
  if (error) setStatus(`복제하지 못함: ${error}`, "error");
}

/** 개수와 거리를 정해 줄지어 복제하는 창을 연다 */
function openRowDialog() {
  if (!selected.size || !canEditMap()) return;
  // 블록이나 고른 묶음의 크기가 다르면 앞에 쓰던 거리가 맞지 않으므로, 열 때마다 바로 옆에 놓이는 거리로 채운다
  rowForm.dx.value = copyDistance(partsToCopy());
  rowForm.dy.value = 0;
  rowForm.dz.value = 0;
  rowForm.dz.disabled = dimension === "2d";
  $("row-error").hidden = true;
  $("row-dialog").showModal();
  rowForm.count.select();
}

rowForm.addEventListener("submit", (e) => {
  e.preventDefault();
  const distance = ["dx", "dy", "dz"].map((k) => Number(rowForm[k].value));
  const error = copySelected(Number(rowForm.count.value), distance, {
    canHide: false,
  });
  $("row-error").textContent = error;
  $("row-error").hidden = !error;
  if (!error) $("row-dialog").close();
});

/** 창이 떠 있는지. 떠 있으면 뒤의 맵이 단축키로 바뀌지 않게 한다 */
const isDialogOpen = () => document.querySelector("dialog[open]") !== null;

/** 복사·붙여넣기가 맵의 블록에 대한 것인지. 입력칸이나 코드 편집기에 있거나 글자를 골랐으면 브라우저에 맡긴다 */
function isClipboardForMap() {
  const el = document.activeElement;
  return (
    !["INPUT", "TEXTAREA", "SELECT"].includes(el.tagName) &&
    !isTextField(el) &&
    getSelection().isCollapsed &&
    !isDialogOpen() &&
    canEditMap()
  );
}

// 키가 아니라 브라우저의 복사·붙여넣기 이벤트를 쓴다. 권한을 묻지 않고 다른 탭과 주고받을 수 있고, 한글 입력 상태에서도 온다
addEventListener("copy", (e) => {
  if (!selected.size || !isClipboardForMap()) return;
  e.preventDefault();
  e.clipboardData.setData(PARTS_TYPE, JSON.stringify(partsToCopy()));
});

// 코드 편집기는 붙여넣기를 직접 처리하므로 그보다 먼저(capture) 받는다
addEventListener(
  "paste",
  (e) => {
    const parts = readParts(e.clipboardData.getData(PARTS_TYPE));
    if (!parts) return;
    // 입력칸이나 코드 편집기에서도 막는다. 붙일 글자가 없어서, 그냥 두면 골라 둔 글자만 지워진다
    e.preventDefault();
    e.stopPropagation();
    if (!isClipboardForMap()) return;
    const error = overLimit(parts.length);
    if (error) {
      setStatus(`붙여넣지 못함: ${error}`, "error");
      return;
    }
    if (!placeParts(parts, view.parts.values(), dimension)) {
      setStatus(
        "붙여넣지 못함: 옆으로 옮긴 자리가 맵의 범위를 넘습니다",
        "error",
      );
      return;
    }
    addCopies(parts);
    if (dimension === "2d" && hasOverlap(parts))
      setStatus("저장 안 됨 · 2D라 z를 0으로 맞추면서 겹친 블록이 있습니다");
  },
  { capture: true },
);

function remove() {
  if (!selected.size) return;
  if (hasLocked(selectedParts())) return warnLocked("지우지");
  for (const id of selected) view.removePart(id);
  select([]);
  markDirty();
  recordEdit();
}

// ---------------------------------------------------------------- 되돌리기 / 다시 실행 (맵만. 스크립트는 코드 편집기가 따로 한다)
function recordEdit(mergeKey = null) {
  mapHistory.record(dimension, view.parts.values(), mergeKey, skyColor);
  updateHistoryButtons();
}

function updateHistoryButtons() {
  $("undo").disabled = !mapHistory.canUndo;
  $("redo").disabled = !mapHistory.canRedo;
}

/** 코드를 크게 보는 동안에는 맵이 가려져 있어, 되돌리거나 붙여 넣어도 무엇이 바뀌었는지 알 수 없다 */
function canEditMap() {
  return !gizmo.dragging && !document.body.classList.contains("max-script");
}

function undo() {
  if (!canEditMap()) return;
  recordEdit(); // 속성 칸에서 고치던 것이 남아 있으면 그것부터 되돌린다
  restore(mapHistory.undo());
}

function redo() {
  if (!canEditMap()) return;
  recordEdit();
  restore(mapHistory.redo());
}

function restore(step) {
  if (!step) return;
  for (const id of step.removed) view.removePart(id);
  for (const part of step.changed) upsert(part);
  // 지웠다 살아난 블록은 맨 뒤에 붙으므로 원래 순서로 다시 놓는다
  const parts = step.ids.map((id) => view.parts.get(id));
  view.parts.clear();
  for (const part of parts) view.parts.set(part.id, part);
  showSky(step.skyColor);
  selected = new Set([...selected].filter((id) => view.parts.has(id)));
  const isDimensionChanged = step.dimension !== dimension;
  if (isDimensionChanged) {
    dimension = $("dimension").value = step.dimension;
    view.setDimension(dimension);
    setupControls();
  }
  // 무엇이 바뀌었는지 보이게 그 블록들을 고른다. 이미 고른 블록 안에서 바뀌었으면 고른 것을 그대로 둔다.
  // 2D/3D 를 바꾼 것이면 거의 모든 블록이 바뀌므로 이때도 그대로 둔다
  const changed = step.changed.map((part) => part.id);
  const isSeen = changed.every((id) => selected.has(id));
  select(isSeen || isDimensionChanged ? selected : changed);
  markDirty();
  updateHistoryButtons();
}

function setMode(mode) {
  // 끄는 동안에 바꾸면 옮긴 거리를 크기로 잘못 읽어 블록이 갑자기 커진다
  if (selected.size > 1 || gizmo.dragging) return;
  gizmoMode = mode;
  attachGizmo();
}

$("add-part").onclick = () => addPart("Part");
$("add-spawn").onclick = () => addPart("Spawn");
$("dup").onclick = duplicate;
$("dup-row").onclick = openRowDialog;
$("row-cancel").onclick = () => $("row-dialog").close();
$("del").onclick = remove;
$("undo").onclick = undo;
$("redo").onclick = redo;
$("mode-move").onclick = () => setMode("translate");
$("mode-scale").onclick = () => setMode("scale");

const stepSelect = $("step");
stepSelect.value = step;
let isStepClicked = false;
stepSelect.onpointerdown = () => (isStepClicked = true);
stepSelect.onblur = () => (isStepClicked = false);
stepSelect.onchange = () => {
  step = readStep(stepSelect.value);
  // 마우스로 골랐으면 바로 화살표 키로 블록을 옮길 수 있게 포커스를 뺀다.
  // 키보드로 고를 때는 화살표를 누를 때마다 change 가 올 수 있어, 빼면 더 고를 수 없다
  if (isStepClicked) stepSelect.blur();
  try {
    localStorage.setItem(STEP_KEY, step);
  } catch {
    /* 저장 공간이 없으면 이 화면에서만 쓴다 */
  }
};

$("dimension").onchange = (e) => {
  const next = e.target.value;
  if (
    next === "2d" &&
    !confirm(
      "2D 모드로 바꾸면 모든 블록이 z=0 평면으로 옮겨집니다.\n" +
        "3D로 다시 바꿔도 원래 z 위치는 돌아오지 않습니다. (이 화면을 벗어나기 전에는 되돌리기로 돌아올 수 있어요)\n" +
        "계속할까요?",
    )
  ) {
    e.target.value = dimension;
    return;
  }
  dimension = next;
  if (dimension === "2d")
    for (const p of view.parts.values()) {
      p.position[2] = 0;
      upsert(p);
    }
  view.setDimension(dimension);
  setupControls();
  showProps();
  markDirty();
  recordEdit();
};

for (const id of ["title", "description", "hosts"])
  $(id).addEventListener("input", markDirty);

// ---------------------------------------------------------------- 게임 설정: 허용 도메인 + 비밀키
function renderSecrets(secrets) {
  const ul = $("secret-list");
  ul.replaceChildren();
  if (!secrets.length)
    ul.innerHTML = '<li class="muted small">등록된 비밀키 없음</li>';
  for (const { name, usable } of secrets) {
    const li = document.createElement("li");
    li.innerHTML = `<code></code> <span class="small"></span> <button class="btn small" type="button">삭제</button>`;
    li.querySelector("code").textContent = name;
    const state = li.querySelector("span");
    // 서버에 암호화 키가 없을 때도 usable이 false다. 그때는 다시 저장해도 막히므로 단정하지 않는다
    state.textContent = usable
      ? "설정됨"
      : "사용할 수 없음: 값을 다시 저장해 보세요";
    state.classList.add(usable ? "muted" : "error");
    li.querySelector("button").onclick = async () => {
      if (!confirm(`비밀키 ${name} 을(를) 삭제할까요?`)) return;
      const r = await api.deleteSecret(name);
      if (r.error) alert("삭제 실패: " + r.error.msg);
      else renderSecrets(r.data);
    };
    ul.appendChild(li);
  }
}
mountTestData();
api.getSecrets().then((r) => {
  if (r.error) $("secret-list").textContent = r.error.msg;
  else renderSecrets(r.data);
});

$("secret-form").onsubmit = async (e) => {
  e.preventDefault();
  const f = e.target;
  const r = await api.putSecret(f.secretName.value.trim(), f.secretValue.value);
  if (r.error) {
    alert("저장 실패: " + r.error.msg);
    return;
  }
  f.secretValue.value = "";
  renderSecrets(r.data);
  // 맵이 아직 저장 안 됐으면 그 표시를 덮지 않는다
  if (!dirty) setStatus("비밀키 저장됨 (새로 열리는 방부터 적용)", "ok");
};

// 기본 입력칸(Monaco 를 못 불러왔을 때): Tab 은 들여쓰기
$("script").addEventListener("keydown", (e) => {
  if (e.key !== "Tab") return;
  e.preventDefault();
  const ta = e.target;
  const s = ta.selectionStart;
  ta.setRangeText("  ", s, ta.selectionEnd, "end");
  ta.dispatchEvent(new Event("input"));
});

/**
 * 글자를 치는 칸인지. 여기서는 브라우저나 코드 편집기의 글자 되돌리기를 그대로 둔다.
 * 숫자 칸은 뺀다. 화살표 키로 바꾼 값은 브라우저가 되돌려 주지 않아서 맵 되돌리기를 쓴다.
 * 상품 가격은 맵과 상관없는 숫자 칸이라 넣는다. 빼면 가격을 되돌리려다 맵이 되돌아간다
 */
function isTextField(el) {
  return (
    el.tagName === "TEXTAREA" ||
    (el.tagName === "INPUT" &&
      !["checkbox", "color", "number"].includes(el.type)) ||
    !!el.closest(".script-body, .product-form input")
  );
}

/** 맵 되돌리기 단축키면 실행할 함수. 한글 입력 상태에서는 key 가 'ㅋ' 일 수 있어 자판 위치로도 본다 */
function historyShortcut(e) {
  if (!(e.ctrlKey || e.metaKey) || e.altKey) return null;
  const key = /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase()
    : { KeyZ: "z", KeyY: "y" }[e.code];
  if (key === "z") return e.shiftKey ? redo : undo;
  return key === "y" && e.ctrlKey ? redo : null;
}

function isSelectAll(e) {
  if (!(e.ctrlKey || e.metaKey) || e.shiftKey || e.altKey) return false;
  return /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase() === "a"
    : e.code === "KeyA";
}

/** Ctrl+F 같은 브라우저의 단축키는 건드리지 않는다 */
function isFocusKey(e) {
  if (e.ctrlKey || e.metaKey || e.altKey) return false;
  return /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase() === "f"
    : e.code === "KeyF";
}

addEventListener("keydown", (e) => {
  const typing = ["INPUT", "TEXTAREA", "SELECT"].includes(
    document.activeElement.tagName,
  );
  if ((e.ctrlKey || e.metaKey) && e.key === "s") {
    e.preventDefault();
    // 되살릴지 고르기 전에 저장하면 뒤에 있는 옛 초안이 저장되고, 되살린 편집이 그 저장과 부딪친다
    if (!$("lost-draft").open) save();
    return;
  }
  if (isDialogOpen()) return;
  const run = historyShortcut(e);
  if (run && !isTextField(document.activeElement)) {
    e.preventDefault();
    run();
    return;
  }
  if (typing) return;
  if ((e.ctrlKey || e.metaKey) && e.key === "d") {
    e.preventDefault();
    duplicate();
  } else if (isSelectAll(e)) {
    e.preventDefault();
    // 코드를 크게 보는 동안에는 맵이 가려져, 고른 줄 모르고 모두 지울 수 있다
    // 손잡이를 끄는 동안에 바꾸면 손잡이 자리가 바뀌어 블록이 튄다
    if (!document.body.classList.contains("max-script") && !gizmo.dragging)
      select(
        selectAllTargets(view.parts.values(), {
          query: treeFilter.value,
          isTreeHidden: document.body.classList.contains("max-view"),
        }).map((part) => part.id),
      );
  } else if (e.key === "Delete" || e.key === "Backspace") {
    // 버튼·링크에 포커스가 있을 때 잘못 눌러 지우지 않게 한다. 맵이나 탐색기를 클릭하면 포커스는 body 로 간다
    if (document.activeElement === document.body) remove();
  } else if (e.key === "1") setMode("translate");
  else if (e.key === "2") setMode("scale");
  else if (isFocusKey(e)) {
    if (canEditMap() && !isTextField(document.activeElement)) focusSelected();
  } else nudge(e);
});

addEventListener("beforeunload", (e) => {
  if (dirty) e.preventDefault();
});

// ---------------------------------------------------------------- 저장 / 테스트 / 발행
function markDirty() {
  dirty = true;
  edits++;
  setStatus("저장 안 됨");
  // 고칠 때마다 쓰면 끄는 동안 느려진다. 1초에 한 번만 보관한다
  backupTimer ??= setTimeout(backUp, 1000);
}

/** 지금 화면에 있는 편집 내용. 저장할 때 보내는 모양 */
function readContent() {
  return {
    title: $("title").value,
    description: $("description").value,
    place: {
      dimension,
      skyColor,
      parts: [...view.parts.values()],
      ...getScripts(),
    },
    allowedHosts: $("hosts")
      .value.split("\n")
      .map((h) => h.trim())
      .filter(Boolean),
  };
}

// ---------------------------------------------------------------- 저장하지 못한 편집 보관 / 되살리기
function backUp() {
  clearTimeout(backupTimer);
  backupTimer = null;
  if (dirty && !backup.write(readContent(), saver.savedAt))
    setStatus(
      "저장 안 됨: 이 브라우저에 보관하지 못했습니다. 저장해 주세요",
      "error",
    );
}
addEventListener("pagehide", backUp); // 마지막 1초 안에 고친 것까지

/** 앞서 저장하지 못하고 닫힌 편집이 있으면 되살릴지 묻는다 */
async function askLostDraft() {
  const lost = await backup.findLost();
  if (!lost || dirty) return; // 묻기 전에 벌써 고치기 시작했으면 다음에 열 때 묻는다
  const dialog = $("lost-draft");
  $("lost-draft-time").textContent = new Date(lost.at).toLocaleString("ko-KR", {
    dateStyle: "short",
    timeStyle: "short",
  });
  $("lost-draft-older").hidden = !lost.olderCount;
  $("lost-draft-older-count").textContent = lost.olderCount;
  $("lost-draft-conflict").hidden = lost.baseSavedAt === saver.savedAt;
  // Esc 로 닫으면 되살릴지 버릴지 알 수 없다. 둘 중 하나를 고르게 한다
  dialog.oncancel = (e) => e.preventDefault();
  dialog.onclose = () => dialog.showModal();
  const close = () => {
    dialog.onclose = null;
    dialog.close();
  };
  $("lost-draft-restore").onclick = () => {
    close();
    backup.restore(lost, saver, (content) =>
      replaceContent({ ...content, game: content }),
    );
    setStatus("되살림 (저장 안 됨)");
  };
  $("lost-draft-discard").onclick = () => {
    close();
    backup.discard(lost);
  };
  dialog.showModal();
}

function setStatus(text, cls = "") {
  $("status").textContent = $("status").title = text; // 길면 잘려 보이니 마우스를 올리면 전체가 보이게
  $("status").className = "status " + cls;
}

function showScriptError(message) {
  const element = $("script-error");
  element.replaceChildren(); // 비어 있으면 줄이 보이지 않는다
  if (!message) return;
  renderScriptError(element, message);
  element.prepend("문법 오류: ");
}

const saver = new DraftSaver({
  savedAt: loaded.data.savedAt,
  api,
  confirm: (message) => confirm(message),
  getEdits: () => edits,
  saveNow,
});

/** @returns 저장한 초안. 실패하면 null */
const save = () => saver.save();

async function saveNow() {
  if (!$("title").value.trim()) {
    setStatus("게임 이름을 입력해 주세요", "error");
    $("title").focus();
    return null;
  }
  const savedEdits = edits;
  const savedLoads = loads;
  const body = readContent();
  setStatus("저장 중...");
  const r = await saver.send(body);
  if (r.cancelled) {
    setStatus("저장 안 됨: 다른 곳에서 먼저 저장했습니다", "error");
    return null;
  }
  if (r.error) {
    setStatus("저장 실패: " + r.error.msg, "error");
    return null;
  }
  const { scriptError } = r.data;
  // 저장하는 동안 예전 버전을 불러왔으면, 화면에 있는 그 버전의 오류를 저장한 초안의 것으로 덮지 않는다
  if (loads === savedLoads) showScriptError(scriptError);
  if (edits !== savedEdits) {
    // 저장하는 동안 또 고쳤다. 그 부분은 아직 저장되지 않았다
    setStatus("저장 안 됨");
    backUp(); // 방금 저장한 초안을 고치는 중인 것으로 다시 보관한다
    return r.data;
  }
  dirty = false;
  backup.clear();
  setStatus(
    scriptError ? "저장됨 (스크립트 오류 있음)" : "저장됨",
    scriptError ? "error" : "ok",
  );
  return r.data;
}

$("save").onclick = save;

// 문법 오류가 있어도 막지 않는다. 플레이 화면의 스크립트 콘솔에 오류가 나온다.
$("test").onclick = async () => {
  $("test").disabled = true;
  const saved = await save();
  $("test").disabled = false; // 뒤로 가기로 돌아왔을 때 잠겨 있지 않게
  // 저장에 실패했거나 저장하는 동안 또 고쳤으면 떠나지 않는다
  if (saved && !dirty) location.href = `/play/${game.id}?draft=1`;
};

$("publish").onclick = async () => {
  $("publish").disabled = true; // 두 번 눌러 버전이 두 개 생기지 않게
  await saveAndPublish();
  $("publish").disabled = false;
};

async function saveAndPublish() {
  const r = await saver.saveAndPublish();
  if (!r) return; // 저장하지 못했다. 이유는 saveNow 가 알렸다
  if (r.scriptError) {
    alert("스크립트 문법 오류가 있어 발행할 수 없습니다.\n" + r.scriptError);
    return;
  }
  if (r.error?.resultCode === "409-11") {
    // 다시 누르면 저장부터 하므로, 덮어쓸지는 거기서 묻는다
    setStatus(
      "발행 안 됨: 그사이 이 게임이 또 저장됐습니다(다른 탭이나 컴퓨터 등). 새 탭에서 열어 확인하거나 다시 발행해 주세요",
      "error",
    );
    return;
  }
  if (r.error) {
    setStatus("발행 실패: " + r.error.msg, "error");
    return;
  }
  setStatus(
    `v${r.data.publishedVersion} 발행됨` +
      (dirty ? " (이후 고친 내용은 저장 안 됨)" : ""),
    "ok",
  );
  showPublished(r.data.publishedVersion);
}

askLostDraft();
