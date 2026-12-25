// 블록을 여러 개 골랐을 때의 계산. 화면(DOM)과 Three.js 를 모르는 부분이라 editor.js 에서 떼어 놓았다.
import {
  MAX_POSITION,
  clampLayer,
  clampPosition,
  clampSize,
} from "./part-limits.js";

const round = (v) => Math.round(v * 100) / 100;

/** 축 하나에서 블록들이 차지하는 범위 */
export function range(parts, axis) {
  let min = Infinity;
  let max = -Infinity;
  for (const { position, size } of parts) {
    min = Math.min(min, position[axis] - size[axis] / 2);
    max = Math.max(max, position[axis] + size[axis] / 2);
  }
  return { min, max };
}

/** 함께 옮길 때 이동 손잡이를 둘 자리. 블록들의 한가운데다 */
export function centerOf(parts) {
  return [0, 1, 2].map((axis) => {
    const { min, max } = range(parts, axis);
    return (min + max) / 2;
  });
}

/**
 * 블록들을 함께 옮긴다. 하나라도 맵의 범위에 닿으면 모두 거기서 멈춘다. 닿은 것만 멈추면 블록끼리의 간격이 무너진다.
 * @returns 실제로 옮긴 거리
 */
export function moveAll(parts, delta) {
  const moved = delta.map((v, axis) => {
    const at = parts.map((part) => part.position[axis]);
    // 이미 범위 밖에 있으면 더 나가지만 못하게 한다. 안으로 당기면 옮기지 않은 축도 튄다
    const min = Math.min(0, -MAX_POSITION - Math.min(...at));
    const max = Math.max(0, MAX_POSITION - Math.max(...at));
    return Math.min(max, Math.max(min, v));
  });
  for (const part of parts)
    part.position = part.position.map((v, axis) => round(v + moved[axis]));
  return moved;
}

/** 잠긴 블록이 섞여 있는지. 하나라도 있으면 고른 것 모두를 옮기거나 지우지 않는다 */
export const hasLocked = (parts) => parts.some((part) => part.locked);

/** 복제한 블록들을 원래 것과 겹치지 않게 옆(+x)으로 옮길 거리. 블록끼리의 간격은 그대로 둔다 */
export function copyDistance(parts) {
  const { min, max } = range(parts, 0);
  return round(max - min) + 1;
}

const number = (v, fallback) =>
  Number.isFinite(parseFloat(v)) ? parseFloat(v) : fallback;

/** 속성 칸 이름 → 그 칸의 값을 블록에 넣는 함수 */
const setters = {
  name: (p, v) => (p.name = v || "Part"),
  kind: (p, v) => (p.kind = v),
  shape: (p, v) => (p.shape = v),
  color: (p, v) => (p.color = v),
  transparency: (p, v) =>
    (p.transparency = Math.min(1, Math.max(0, number(v, 0)))),
  layer: (p, v) => (p.layer = clampLayer(number(v, 0))),
  canCollide: (p, v) => (p.canCollide = v),
  locked: (p, v) => (p.locked = v),
  text: (p, v) => (p.text = v),
};
["px", "py", "pz"].forEach((field, i) => {
  setters[field] = (p, v) =>
    (p.position[i] = clampPosition(number(v, p.position[i])));
});
["sx", "sy", "sz"].forEach((field, i) => {
  setters[field] = (p, v) => (p.size[i] = clampSize(number(v, p.size[i])));
});

/**
 * 고친 칸 하나의 값만 모든 블록에 넣는다. 다른 칸까지 넣으면 나머지 값도 똑같아진다.
 * 값이 서로 달라 비어 있던 칸을 다시 비우면 고치지 않은 것으로 보고 원래 값으로 돌려놓는다.
 * 여러 블록의 크기 칸은 비울 값이 없으므로, 값이 같던 칸을 비워도 원래 크기로 돌려놓는다.
 * @param shownParts 칸에 값을 보여 준 때의 블록들. parts 와 순서가 같다
 */
export function setField(parts, field, value, shownParts) {
  const axis = ["sx", "sy", "sz"].indexOf(field);
  if (value === "" && axis !== -1 && parts.length > 1) {
    parts.forEach((part, i) => (part.size[axis] = shownParts[i].size[axis]));
    return;
  }
  const isRestored =
    value === "" && sharedValue(shownParts, (p) => p[field]) === null;
  parts.forEach((part, i) => {
    if (isRestored) part[field] = shownParts[i][field];
    else setters[field](part, value);
  });
}

/** @returns 모든 블록의 값이 같으면 그 값, 하나라도 다르면 null */
export function sharedValue(parts, read) {
  const first = read(parts[0]);
  return parts.every((part) => read(part) === first) ? first : null;
}

/** @returns 글자를 쓸 수 있는 상자가 하나라도 있으면 true. shape 가 없는 예전 블록은 상자다 */
export function hasBlock(parts) {
  return parts.some((part) => (part.shape || "Block") === "Block");
}
