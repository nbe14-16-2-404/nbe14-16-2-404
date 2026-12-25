// F 를 눌렀을 때 카메라를 둘 자리의 계산. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";
import * as THREE from "three";

import { focus2d, focus3d } from "../../public/studio/focus-view.js";

const box = (position, size) => ({ position, size });
const FAR = 3000;

/** map-controls.js 처럼 옮긴 실제 카메라. 블록의 꼭짓점이 화면(-1~1) 안에 드는지 본다 */
function look(parts, direction, aspect = 1.6) {
  const camera = new THREE.PerspectiveCamera(60, aspect, 0.1, FAR);
  const forward = new THREE.Vector3(...direction).normalize().toArray();
  const { target, position } = focus3d(parts, forward, camera);
  camera.position.set(...position);
  camera.lookAt(...target);
  camera.updateMatrixWorld();
  const distance = Math.hypot(...position.map((v, i) => v - target[i]));
  return { camera, forward, target, position, distance };
}
function corners({ position, size }) {
  const signs = [-1, 1];
  return signs.flatMap((x) =>
    signs.flatMap((y) =>
      signs.map((z) =>
        new THREE.Vector3(x, y, z)
          .multiply(new THREE.Vector3(...size).multiplyScalar(0.5))
          .add(new THREE.Vector3(...position)),
      ),
    ),
  );
}
const isSeen = (camera, part) =>
  corners(part).every((corner) =>
    corner
      .project(camera)
      .toArray()
      .every((v) => Math.abs(v) <= 1),
  );

const DIRECTIONS = [
  [-30, -30, -50],
  [0, 0, -1],
  [0, -1, 0.001],
  [1, 0.5, 0.2],
];

test("3D: 고른 블록이 모두 화면에 들어오고, 보는 방향은 그대로다", () => {
  const parts = [box([100, 5, -40], [4, 1, 4]), box([130, 20, 10], [10, 2, 6])];
  for (const direction of DIRECTIONS)
    for (const aspect of [0.4, 1, 2.5]) {
      const { camera, forward, target, position, distance } = look(
        parts,
        direction,
        aspect,
      );
      assert.deepEqual(target, [116.5, 12.75, -14.5]);
      assert.ok(parts.every((part) => isSeen(camera, part)));
      position.forEach((v, i) =>
        assert.ok(Math.abs(target[i] - v - forward[i] * distance) < 1e-9),
      );
    }
});

test("3D: 아주 작은 블록에도 너무 가까이 가지 않는다", () => {
  const tiny = look([box([0, 0, 0], [0.1, 0.1, 0.1])], [0, 0, -1]);
  assert.ok(tiny.distance > 5 && tiny.distance < 10);
});

test("3D: 큰 바닥도 뒤쪽 끝까지 far 안에 든다", () => {
  const floor = box([0, 0, 0], [2000, 1, 2000]);
  for (const direction of DIRECTIONS) {
    const { camera, distance } = look([floor], direction);
    const eye = camera.position;
    const forward = camera.getWorldDirection(new THREE.Vector3());
    const depths = corners(floor).map((c) => c.sub(eye).dot(forward));
    assert.ok(Math.max(...depths) <= FAR + 1e-6);
    assert.ok(distance > 0);
  }
});

test("3D: 가장 큰 블록에서도 블록 속으로 들어가지 않는다", () => {
  for (const direction of [...DIRECTIONS, [1, 1, 1]]) {
    const { position, distance } = look(
      [box([0, 0, 0], [2000, 2000, 2000])],
      direction,
    );
    assert.ok(position.some((v) => Math.abs(v) > 1000));
    assert.ok(distance < FAR);
  }
});

test("3D: 한 화면에 담을 수 없게 흩어져 있어도 빈 곳을 바짝 확대하지 않고, 가운데는 far 안에 둔다", () => {
  for (const at of [1500, 3000, 5000]) {
    const parts = [box([-at, 0, -at], [2, 2, 2]), box([at, 0, at], [2, 2, 2])];
    for (const direction of DIRECTIONS) {
      const { distance } = look(parts, direction);
      assert.ok(distance >= FAR / 2 && distance < FAR, `${at}: ${distance}`);
    }
  }
});

test("2D: 가운데로 옮기고, 가로와 세로가 모두 들어오게 zoom 을 맞춘다", () => {
  const screen = { width: 72, height: 36 };
  for (const size of [
    [200, 10, 6],
    [10, 200, 6],
  ]) {
    const { x, y, zoom } = focus2d([box([50, -20, 0], size)], screen);
    assert.deepEqual([x, y], [50, -20]);
    assert.ok(size[0] < screen.width / zoom);
    assert.ok(size[1] < screen.height / zoom);
  }
});

test("2D: 아주 작은 블록을 지나치게 확대하지 않는다", () => {
  const { zoom } = focus2d([box([0, 0, 0], [0.1, 0.1, 6])], {
    width: 72,
    height: 36,
  });
  assert.ok(zoom > 3 && zoom < 6);
});
