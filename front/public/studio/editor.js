// 웹 에디터 (로블록스 Studio 에 해당).
//
//  - 가운데: 3D/2D 뷰. 블록 클릭으로 선택, 기즈모(화살표)로 이동·크기 조절
//  - 왼쪽: 탐색기(블록 목록 + 서버 스크립트), 오른쪽: 속성 패널, 아래: 스크립트 편집기
//  - 저장 = 초안 저장, 발행 = 초안을 공개 버전으로 복사. 테스트 플레이 = 저장하고 /play/게임번호?draft=1 로 이동
//
// 에디터는 렌더링을 engine.js 의 SceneView 와 함께 쓴다. 그래서 에디터에서 보이는 모습 = 플레이 화면 모습.
import * as THREE from "three";

import { align, spread } from "./align.js";
import * as api from "./api.js";
import {
  MAX_PARTS,
  copyInRow,
  hasOverlap,
  isRowHidden,
  placeParts,
} from "./clipboard.js";
import { mountCodeEditor } from "./code-editor.js";
import { DraftBackup } from "./draft-backup.js";
import { DraftSaver } from "./draft-saver.js";
import { DEFAULT_SKY_COLOR, SceneView } from "./engine.js";
import { hostWarning, mountGameFile } from "./game-file.js";
import { MapHistory } from "./history.js";
import { askLostDraft } from "./lost-draft.js";
import { mountMapClipboard } from "./map-clipboard.js";
import {
  attachGizmo,
  focusSelected,
  isDragging,
  mountMapControls,
  setMode,
  setupControls,
  updateControls,
  viewCenter,
} from "./map-controls.js";
import { copyDistance, hasLocked, moveAll } from "./multi-edit.js";
import { nudgeDelta } from "./nudge.js";
import { showOutlines } from "./outlines.js";
import { selectAllTargets } from "./part-filter.js";
import { clampPosition } from "./part-limits.js";
import { mountTree, renderTree, treeQuery } from "./part-tree.js";
import { mountProducts } from "./products.js";
import { fillPlacement, mountProps, showProps } from "./props-panel.js";
import { mountRowDialog, showRowDialog } from "./row-dialog.js";
import { mountScriptErrors } from "./script-errors.js";
import {
  getScripts,
  openFromAddress,
  openScripts,
  renderScriptError,
  replaceScripts,
} from "./script-files.js";
import { mountSecrets } from "./secrets.js";
import {
  historyShortcut,
  isDialogOpen,
  isFocusKey,
  isSelectAll,
  isTextField,
} from "./shortcuts.js";
import { getStep, mountStepSelect } from "./step-select.js";
import { mountTestData } from "./test-data.js";
import { mountVersions } from "./versions.js";

const $ = (id) => document.getElementById(id);

let view;
let dimension = "3d";
let skyColor;
let selected = new Set(); // 고른 블록의 id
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
mountMapControls(view, {
  selectedParts,
  onDrag: showDragged,
  onDragEnd: () => recordEdit(),
  onClick: (id, e) => {
    if (id) pick(id, e);
    else if (!e.shiftKey) select([]);
  },
});
mountTree({
  getParts: () => view.parts.values(),
  getSelected: () => selected,
  pick,
});
renderTree();
setStatus(
  game.publishedVersion > 0
    ? `${game.status === "DRAFT" ? "공개 내림" : "공개"} v${game.publishedVersion}`
    : "아직 발행 안 됨",
);
showScriptError(loaded.data.scriptError);
mountProducts();
mountGameFile(readContent, loadFile);
if (game.publishedVersion > 0) showPublished(game.publishedVersion);

(function loop() {
  updateControls();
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

/** 예전에 발행한 버전으로 편집 화면을 바꾼다 */
function loadVersion(version, data) {
  if (!confirmReplace(`v${version}`)) return;
  replaceContent(data);
  setStatus(`v${version} 불러옴 (저장 안 됨)`);
}

/** 내보낸 게임 파일로 편집 화면을 바꾼다 */
function loadFile(name, content) {
  if (!confirmReplace(name, hostWarning(content.allowedHosts))) return;
  replaceContent({ ...content, game: content });
  setStatus(`${name} 불러옴 (저장 안 됨)`);
}

/**
 * 저장하기 전에는 서버의 초안이 그대로다. 테스트 플레이와 발행도 먼저 저장한다
 * @param warning 덧붙일 주의
 */
function confirmReplace(source, warning = "") {
  return confirm(
    `${source}을(를) 불러올까요?\n` +
      "이름, 설명, 허용 도메인, 맵, 스크립트가 모두 불러온 내용으로 바뀝니다. 비밀키, 저장값, 상품은 바뀌지 않습니다.\n" +
      (dirty ? "저장하지 않은 내용은 바로 사라집니다.\n" : "") +
      warning +
      "\n불러온 뒤 저장, 테스트 플레이, 발행 중 하나를 하면 지금 초안이 이 내용으로 바뀌고 되돌릴 수 없습니다. " +
      "그 전에 새로고침하고 편집을 버리면 마지막으로 저장한 초안으로 돌아옵니다.",
  );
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

// ---------------------------------------------------------------- 블록 그리기 / 옮기기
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

/** 손잡이로 끌어 자리나 크기가 바뀐 블록들을 보여 준다 */
function showDragged(parts) {
  for (const part of parts) upsert(part);
  if (parts.length === 1) fillPlacement(parts[0], dimension);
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
    step: getStep(),
    isBig: e.shiftKey,
  });
  if (!delta) return;
  e.preventDefault(); // 방금 클릭한 탐색기나 속성 칸이 함께 스크롤되지 않게
  const parts = selectedParts();
  if (hasLocked(parts)) return warnLocked("옮기지");
  moveAll(parts, delta);
  for (const part of parts) upsert(part);
  attachGizmo(); // 여러 개일 때 손잡이도 따라가게
  if (parts.length === 1) fillPlacement(parts[0], dimension);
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

// ---------------------------------------------------------------- 선택 / 탐색기 / 속성
function select(ids) {
  selected = new Set(ids);
  attachGizmo();
  renderOutlines();
  showProps(selectedParts(), dimension);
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

/** 여러 개를 골랐을 때는 손잡이가 하나뿐이고 잠긴 블록에는 손잡이가 없어서, 고른 블록마다 테두리를 그려 보여 준다 */
function renderOutlines() {
  const isShown = selected.size > 1 || hasLocked(selectedParts());
  showOutlines(isShown ? [...selected].map((id) => view.meshes.get(id)) : []);
}

mountProps({
  selectedParts,
  onInput(parts, name) {
    for (const part of parts) upsert(part);
    // 여러 개의 크기를 바꾸면 한가운데도 바뀌므로 손잡이를 다시 맞춘다
    if (name === "locked" || parts.length > 1) attachGizmo();
    if (name === "locked") renderOutlines();
    renderTree();
    markDirty();
    $("undo").disabled = false; // 아직 기록 전이지만 바로 되돌리기를 누를 수 있게
  },
  onCommit(name) {
    // 숫자 칸은 화살표 키 한 번마다 change 가 온다. 이어서 바꾸면 한 단계로 묶는다
    recordEdit(name && `${[...selected]}.${name}`);
    showProps(selectedParts(), dimension); // 고친 칸은 이제 모든 블록이 같은 값이다. "여러 값" 표시를 지운다
  },
  arrange,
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

// 블록의 색 칸처럼 고르는 동안 바로 보여 주고, 다 골랐을 때 한 번만 기록한다
$("sky-color").addEventListener("input", (e) => {
  showSky(e.target.value);
  markDirty();
  $("undo").disabled = false;
});
$("sky-color").addEventListener("change", () => recordEdit());

// ---------------------------------------------------------------- 툴바
function addPart(kind) {
  const t = viewCenter();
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
  if (!selected.size || isDragging()) return;
  const error = copySelected(1, [copyDistance(partsToCopy()), 0, 0], {
    canHide: true, // 같은 블록을 골라 두 번 복제할 수 있다
  });
  if (error) setStatus(`복제하지 못함: ${error}`, "error");
}

/** 개수와 거리를 정해 줄지어 복제하는 창을 연다 */
function openRowDialog() {
  if (!selected.size || !canEditMap()) return;
  // 블록이나 고른 묶음의 크기가 다르면 앞에 쓰던 거리가 맞지 않으므로, 열 때마다 바로 옆에 놓이는 거리로 채운다
  showRowDialog(copyDistance(partsToCopy()), dimension);
}
mountRowDialog((count, distance) =>
  copySelected(count, distance, { canHide: false }),
);

/** 복사해 온 블록들을 맵에 놓는다 */
function paste(parts) {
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
}
mountMapClipboard({ canEditMap, partsToCopy, paste });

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
  return !isDragging() && !document.body.classList.contains("max-script");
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

$("add-part").onclick = () => addPart("Part");
$("add-spawn").onclick = () => addPart("Spawn");
$("dup").onclick = duplicate;
$("dup-row").onclick = openRowDialog;
$("del").onclick = remove;
$("undo").onclick = undo;
$("redo").onclick = redo;
mountStepSelect();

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
  showProps(selectedParts(), dimension);
  markDirty();
  recordEdit();
};

for (const id of ["title", "description", "hosts"])
  $(id).addEventListener("input", markDirty);

mountTestData();
mountSecrets(() => {
  // 맵이 아직 저장 안 됐으면 그 표시를 덮지 않는다
  if (!dirty) setStatus("비밀키 저장됨 (새로 열리는 방부터 적용)", "ok");
});

// ---------------------------------------------------------------- 단축키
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
  const action = historyShortcut(e);
  if (action && !isTextField(document.activeElement)) {
    e.preventDefault();
    if (action === "undo") undo();
    else redo();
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
    if (!document.body.classList.contains("max-script") && !isDragging())
      select(
        selectAllTargets(view.parts.values(), {
          query: treeQuery(),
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
addEventListener("pagehide", () => {
  backUp(); // 마지막 1초 안에 고친 것까지
  backup.release();
});
addEventListener("pageshow", async (e) => {
  if (!e.persisted) return;
  await backup.resume();
  backUp(); // 떠난 사이 보관본이 지워졌거나 넘어갔을 수 있다
});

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

askLostDraft({
  backup,
  saver,
  isDirty: () => dirty,
  restore(lost) {
    backup.restore(lost, saver, (content) =>
      replaceContent({ ...content, game: content }),
    );
    setStatus("되살림 (저장 안 됨)");
  },
});
