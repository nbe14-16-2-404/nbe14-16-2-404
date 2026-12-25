// 고른 블록에 그리는 테두리.
import * as THREE from "three";

import { UNIT_EDGES } from "./engine.js";

const outlineMaterial = new THREE.LineBasicMaterial({
  color: "#ff9500",
  depthTest: false, // 다른 블록에 가려도 보이게
  transparent: true, // 불투명한 블록을 다 그린 뒤에 그려지게
});
let outlines = [];

/** 이 블록들에만 테두리를 그린다. 앞서 그린 테두리는 지운다 */
export function showOutlines(meshes) {
  for (const outline of outlines) outline.removeFromParent();
  outlines = [];
  for (const mesh of meshes) {
    const outline = new THREE.LineSegments(UNIT_EDGES, outlineMaterial);
    outline.renderOrder = 1;
    mesh.add(outline); // 블록에 붙여 두면 옮길 때 따라간다
    outlines.push(outline);
  }
}
