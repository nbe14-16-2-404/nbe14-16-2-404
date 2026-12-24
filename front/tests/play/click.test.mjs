// 플레이 화면에서 블록 클릭을 가리는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";
import * as THREE from "three";

import { pickPart } from "../../public/studio/engine.js";
import { ClickGesture, canReach } from "../../src/domain/play/click.ts";

test("왼쪽 버튼을 거의 움직이지 않고 뗐을 때만 클릭이다", () => {
  const gesture = new ClickGesture();
  const press = (button, ...moves) => {
    gesture.down(button);
    for (const [dx, dy] of moves) gesture.move(dx, dy);
    return gesture.up();
  };

  assert.equal(press(0), true);
  assert.equal(press(0, [2, 0], [0, 2]), true);
  // 시점을 돌린 것. 제자리로 돌아와도 클릭이 아니다
  assert.equal(press(0, [30, 0], [-30, 0]), false);
  assert.equal(press(2), false);
  // 다른 곳(버튼 등)에서 누르고 화면 위에서 뗐다
  assert.equal(gesture.up(), false);
});

test("거리는 블록의 중심이 아니라 표면까지 잰다", () => {
  const part = { position: [0, 0, 0], size: [20, 2, 2] };

  assert.equal(canReach([0, 0, 0], part), true);
  assert.equal(canReach([42, 0, 0], part), true);
  assert.equal(canReach([42.1, 0, 0], part), false);
  assert.equal(canReach([0, 33, 0], part), true);
  assert.equal(canReach([0, 33.1, 0], part), false);
});

test("앞의 블록이 가리면 뒤의 블록은 고르지 않는다. 안 보이는 블록은 클릭을 받을 때만 고른다", () => {
  const block = (partId, z, visible = true) => {
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(2, 2, 2));
    mesh.position.z = z;
    mesh.visible = visible;
    mesh.userData.partId = partId;
    mesh.updateMatrixWorld();
    return mesh;
  };
  const ray = new THREE.Raycaster(
    new THREE.Vector3(0, 0, 0),
    new THREE.Vector3(0, 0, -1),
  );
  const pick = (meshes, ...targets) =>
    pickPart(ray, meshes, (id) => targets.includes(id));
  const button = block("버튼", -20);

  assert.equal(pick([button, block("벽", -10)], "버튼"), "벽");
  assert.equal(pick([button, block("투명", -10, false)], "버튼"), "버튼");
  assert.equal(
    pick([button, block("투명", -10, false)], "버튼", "투명"),
    "투명",
  );
  assert.equal(pick([], "버튼"), null);
});
