// 2D에서 블록을 그리는 순서(layer). 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";
import * as THREE from "three";
import { OrbitControls } from "three/examples/jsm/controls/OrbitControls.js";

import {
  GRID_Z,
  SceneView,
  createOrthoCamera,
} from "../../public/studio/engine.js";

/** WebGL 화면 없이 블록과 카메라만 있는 장면. 화면은 100x100 이고 원점이 가운데다 */
function createView(dimension) {
  const ortho = createOrthoCamera();
  ortho.position.y = 0;
  ortho.updateMatrixWorld();
  const domElement = {
    getBoundingClientRect: () => ({ left: 0, top: 0, width: 100, height: 100 }),
  };
  return Object.assign(Object.create(SceneView.prototype), {
    scene: new THREE.Scene(),
    parts: new Map(),
    meshes: new Map(),
    textPixels: 0,
    renderer: { domElement },
    lights: { "2d": {}, "3d": {} },
    resize() {},
    dimension,
    ortho,
  });
}
const part = (id, layer, depth) => ({
  id,
  layer,
  position: [0, 0, 0],
  size: [4, 4, depth],
  color: "#ffffff",
});

test("2D에서는 두께와 상관없이 순서가 큰 블록이 앞에 보이고, 앞에 보이는 블록이 눌린다", () => {
  const view = createView("2d");
  const top = () => {
    view.scene.updateMatrixWorld();
    return view.partAt(50, 50, () => false);
  };
  view.upsertPart(part("두꺼움", 0, 2000));
  view.upsertPart(part("얇음", undefined, 0.1));
  assert.equal(top(), "두꺼움"); // 순서가 같으면 예전처럼 두꺼운 쪽
  view.upsertPart(part("얇음", 1, 0.1));
  assert.equal(top(), "얇음");
  view.upsertPart(part("두꺼움", 10, 2000));
  assert.equal(top(), "두꺼움");
  view.upsertPart(part("두꺼움", -10, 2000));
  view.upsertPart(part("얇음", -9, 0.1));
  assert.equal(top(), "얇음");
});

test("캐릭터는 두께와 상관없이 음수인 블록보다 앞, 양수인 블록보다 뒤다", () => {
  const view = createView("2d");
  const zOf = (layer, depth) =>
    view.upsertPart(part("a", layer, depth)).position.z;
  const avatarHalf = 3; // 가장 큰 캐릭터(3배)의 두께의 절반
  assert.ok(zOf(-1, 2000) + 1000 < -avatarHalf);
  assert.ok(zOf(1, 0.1) - 0.05 > avatarHalf);
});

test("가장 앞과 뒤의 가장 두꺼운 블록, 격자가 모두 카메라에 보이는 범위 안이다", () => {
  const view = createView("2d");
  const front = view.upsertPart(part("a", 10, 2000)).position.z + 1000;
  const back = view.upsertPart(part("b", -10, 2000)).position.z - 1000;
  // 화면에서의 깊이. -1(가장 앞)~1(가장 뒤) 밖이면 그려지지 않는다
  const [near, far, grid] = [front, back, GRID_Z].map(
    (z) => new THREE.Vector3(0, 0, z).project(view.ortho).z,
  );
  assert.ok(-1 < near && near < far && far < grid && grid < 1);
});

test("메시만 밀고 블록의 자리는 그대로 둔다. 3D에서는 밀지 않고, 2D로 바꾸면 민다", () => {
  const view = createView("3d");
  const data = part("a", 2, 4);
  const mesh = view.upsertPart(data);
  assert.equal(mesh.position.z, 0);

  view.setDimension("2d");
  const { z } = mesh.position;
  assert.ok(z > 0);
  view.movePart("a", [5, 6, 0]);
  assert.deepEqual(mesh.position.toArray(), [5, 6, z]);
  assert.deepEqual(data.position, [5, 6, 0]);

  view.setDimension("3d");
  assert.deepEqual(mesh.position.toArray(), [5, 6, 0]);
});

test("에디터가 카메라를 움직여도 순서가 같은 블록은 높이와 상관없이 깊이가 같다", () => {
  for (const [x, y] of [
    [0, 5],
    [13.37, 7.13],
    [-120.4, 33.3],
  ]) {
    const camera = createOrthoCamera();
    camera.position.set(x, y, camera.position.z);
    const controls = new OrbitControls(camera, null);
    controls.target.set(x, y, 0);
    controls.update();
    camera.updateMatrixWorld();
    // three가 투명한 물체를 정렬할 때처럼 두 행렬을 먼저 합친다. 따로 곱하면 오차가 사라져 문제가 보이지 않는다
    const matrix = new THREE.Matrix4().multiplyMatrices(
      camera.projectionMatrix,
      camera.matrixWorldInverse,
    );
    const depths = [-20, 0, 3, 12.25, 40].map(
      (py) => new THREE.Vector4(x, py, 0, 1).applyMatrix4(matrix).z,
    );
    assert.equal(new Set(depths).size, 1, String(depths));
  }
});
