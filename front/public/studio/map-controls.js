// 맵 화면의 카메라, 이동·크기 손잡이(기즈모), 클릭으로 블록 고르기.
// 어떤 블록을 골랐는지는 editor.js 가 안다. 손잡이를 끌면 블록 데이터를 바꾸고, 다시 그리고 기록하는 일은 editor.js 에 맡긴다.
import * as THREE from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import { TransformControls } from "three/addons/controls/TransformControls.js";

import { GRID_Z } from "./engine.js";
import { focus2d, focus3d } from "./focus-view.js";
import { centerOf, hasLocked, moveAll } from "./multi-edit.js";
import { dragDelta, dragSizeByAxis, dragSizeEvenly } from "./nudge.js";
import { getStep } from "./step-select.js";

const $ = (id) => document.getElementById(id);

let view, orbit, gizmo, grid;
let selectedParts, onDrag, onDragEnd, onClick;
const pivot = new THREE.Object3D(); // 여러 개를 골랐을 때 이동 손잡이를 붙이는, 보이지 않는 점
let drag = null; // 손잡이를 끌기 시작한 때의 자리와 크기, 그동안 블록들을 옮긴 거리
let gizmoMode = "translate";
let press = null; // 맵을 누른 자리, 그때 손잡이 위였는지, 그 손잡이로 블록을 옮기거나 키웠는지

/**
 * @param sceneView SceneView
 * @param callbacks.selectedParts 고른 블록들을 주는 함수
 * @param callbacks.onDrag 손잡이를 끄는 동안 자리나 크기가 바뀐 블록들을 받는 함수
 * @param callbacks.onDragEnd 손잡이를 놓았을 때 부르는 함수
 * @param callbacks.onClick 맵을 클릭했을 때 그 자리의 블록 id(없으면 null)와 마우스 이벤트를 받는 함수
 */
export function mountMapControls(sceneView, callbacks) {
  view = sceneView;
  ({ selectedParts, onDrag, onDragEnd, onClick } = callbacks);
  setupControls();

  // 놓을 때는 three.js 가 누른 손잡이(axis)를 이미 지웠을 수 있어 누를 때 본다.
  // 캔버스가 아니라 부모에서 들어야, 언제 만든 손잡이든 자기가 눌렸는지 정한 뒤에 받는다
  view.renderer.domElement.parentElement.addEventListener(
    "pointerdown",
    ({ clientX, clientY }) => {
      press = { clientX, clientY, onGizmo: !!gizmo.axis, hasChanged: false };
    },
  );
  // 클릭으로 선택 (드래그로 카메라를 돌린 경우는 제외)
  view.renderer.domElement.addEventListener("pointerup", (e) => {
    if (
      !press ||
      Math.hypot(e.clientX - press.clientX, e.clientY - press.clientY) > 4
    )
      return;
    // 손잡이를 누른 것은 클릭이 아니다. 다만 손잡이가 고른 블록의 가운데를 덮으므로, 그 블록을 Shift+클릭해 빼는 것은 받는다
    if (press.onGizmo && (!e.shiftKey || press.hasChanged)) return;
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
    const id = hit ? hit.object.userData.partId : null;
    if (press.onGizmo && !selectedParts().some((part) => part.id === id))
      return;
    onClick(id, e);
  });
  $("mode-move").onclick = () => setMode("translate");
  $("mode-scale").onclick = () => setMode("scale");
}

/** 화면을 그리기 전마다 부른다 */
export const updateControls = () => orbit.update();

/** 손잡이를 끄는 중인지 */
export const isDragging = () => gizmo.dragging;

/** 화면 가운데에 있는 맵의 자리 */
export const viewCenter = () => orbit.target;

/** 카메라와 손잡이를 새로 만든다. view 의 2D/3D 를 바꾼 뒤에 부른다 */
export function setupControls() {
  const dom = view.renderer.domElement;
  const is2d = view.dimension === "2d";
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
    } else onDragEnd(); // 끄는 동안이 아니라 손을 뗄 때 한 번만 기록한다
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
export function focusSelected() {
  const parts = selectedParts();
  if (!parts.length) return;
  const { camera } = view;
  if (view.dimension === "2d") {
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
export function attachGizmo() {
  const parts = selectedParts();
  const isMany = parts.length > 1;
  const mode = isMany ? "translate" : gizmoMode;
  gizmo.setMode(mode);
  $("mode-move").classList.toggle("on", mode === "translate");
  $("mode-scale").classList.toggle("on", mode === "scale");
  $("mode-scale").disabled = isMany;
  if (hasLocked(parts)) gizmo.detach();
  else if (isMany) {
    pivot.position.set(...centerOf(parts));
    gizmo.attach(pivot);
  } else if (parts.length) gizmo.attach(view.meshes.get(parts[0].id));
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
      getStep(),
    );
  // 가운데는 모든 변을 함께 바꾼다. 화면에서 오른쪽이나 위로 끌면 커지고, 왼쪽이나 아래로 끌면 작아진다
  const moved = pointEnd.clone().sub(pointStart);
  const [right, up] = [0, 1].map((column) =>
    new THREE.Vector3().setFromMatrixColumn(view.camera.matrixWorld, column),
  );
  return dragSizeEvenly(drag.size, moved.dot(right) + moved.dot(up), getStep());
}

/** 기즈모로 끌 때: 끌기 시작한 때부터 간격만큼씩 블록 데이터를 옮기거나 키운다 */
function onGizmoChange() {
  const parts = selectedParts();
  const { object } = gizmo;
  if (!parts.length || !object) return;
  if (gizmo.mode === "scale") {
    parts[0].size = draggedSize();
    press.hasChanged = parts[0].size.some((v, axis) => v !== drag.size[axis]);
  } else {
    const delta = dragDelta(
      drag.position,
      object.position.toArray(),
      getStep(),
    );
    if (view.dimension === "2d") delta[2] = 0;
    // 맵의 범위에 닿으면 끈 만큼 다 가지 못한다
    const moved = moveAll(
      parts,
      delta.map((v, axis) => v - drag.moved[axis]),
    );
    drag.moved = drag.moved.map((v, axis) => v + moved[axis]);
    press.hasChanged = drag.moved.some((v) => v !== 0);
    // 손잡이도 블록이 있는 자리에 둔다
    object.position.set(
      ...drag.position.map((v, axis) => v + drag.moved[axis]),
    );
  }
  onDrag(parts);
}

export function setMode(mode) {
  // 끄는 동안에 바꾸면 옮긴 거리를 크기로 잘못 읽어 블록이 갑자기 커진다
  if (selectedParts().length > 1 || gizmo.dragging) return;
  gizmoMode = mode;
  attachGizmo();
}
