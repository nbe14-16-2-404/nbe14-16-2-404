// 2D에서 블록 앞면이 고른 색 그대로 보이는지. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";
import * as THREE from "three";

import { SceneView, createLights2d } from "../../public/studio/engine.js";

/** three 의 HemisphereLight 계산과 같다. normal 쪽을 보는 면의 밝기이고, 1이면 고른 색 그대로다 */
function brightness(light, normal) {
  const towardSky = 0.5 * normal.dot(light.position.clone().normalize()) + 0.5;
  const color = light.groundColor.clone().lerp(light.color, towardSky);
  return color.multiplyScalar(light.intensity / Math.PI).toArray();
}

test("2D 조명에서 앞면은 고른 색 그대로고, 오른쪽 위를 보는 면은 더 밝다", () => {
  const light = createLights2d();
  for (const channel of brightness(light, new THREE.Vector3(0, 0, 1)))
    assert.ok(Math.abs(channel - 1) < 1e-9, `앞면 밝기 ${channel}`);

  const [right] = brightness(light, new THREE.Vector3(1, 0, 0));
  const [left] = brightness(light, new THREE.Vector3(-1, 0, 0));
  assert.ok(right > 1 && left < 1);
});

test("화면 방식을 바꾸면 그 방식의 조명만 켜진다", () => {
  const view = Object.assign(Object.create(SceneView.prototype), {
    parts: new Map(),
    lights: { "2d": new THREE.Group(), "3d": new THREE.Group() },
    resize() {},
  });
  const visible = () => [view.lights["2d"].visible, view.lights["3d"].visible];

  view.setDimension("2d");
  assert.deepEqual(visible(), [true, false]);
  view.setDimension("3d");
  assert.deepEqual(visible(), [false, true]);
});
