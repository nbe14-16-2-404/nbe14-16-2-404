// 블록의 모양에 따라 그리는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";
import * as THREE from "three";

import { SceneView } from "../../public/studio/engine.js";

/** WebGL 화면 없이 블록만 다루는 장면 */
function createView() {
  const view = Object.create(SceneView.prototype);
  return Object.assign(view, {
    scene: new THREE.Scene(),
    parts: new Map(),
    meshes: new Map(),
    textPixels: 0,
  });
}
const part = (shape) => ({
  id: "a",
  position: [0, 0, 0],
  size: [2, 4, 2],
  color: "#ffffff",
  shape,
});

test("모양을 바꾸면 같은 블록이 새 모양으로 보인다. 모르는 모양은 상자다", () => {
  const view = createView();
  const typeOf = (shape) => view.upsertPart(part(shape)).geometry.type;
  assert.equal(typeOf(undefined), "BoxGeometry");
  assert.equal(typeOf("Ball"), "SphereGeometry");
  assert.equal(typeOf("Cylinder"), "CylinderGeometry");
  assert.equal(typeOf("Block"), "BoxGeometry");
  assert.equal(typeOf("constructor"), "BoxGeometry");
  assert.equal(view.meshes.size, 1);
});

test("모든 모양은 블록의 크기에 꼭 맞는다", () => {
  const view = createView();
  for (const shape of ["Block", "Ball", "Cylinder"]) {
    const mesh = view.upsertPart(part(shape));
    mesh.geometry.computeBoundingBox();
    const size = mesh.geometry.boundingBox.getSize(new THREE.Vector3());
    for (const v of size.toArray()) assert.ok(Math.abs(v - 1) < 1e-6, shape);
  }
});

test("글자는 상자에만 붙이고, 공으로 바꾸면 뗀다", () => {
  const view = createView();
  const mesh = view.upsertPart({ ...part("Ball"), text: "안녕" });
  assert.equal(mesh.material, mesh.userData.base);
});
