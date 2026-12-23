// 블록을 여러 개 골랐을 때의 계산. 화면(DOM)과 Three.js 를 모르는 부분이라 editor.js 에서 떼어 놓았다.

const SNAP = 0.5; // 이동 손잡이가 움직이는 간격 (editor.js 의 setTranslationSnap)

const round = (v) => Math.round(v * 100) / 100;

/** 축 하나에서 블록들이 차지하는 범위 */
function range(parts, axis) {
  let min = Infinity;
  let max = -Infinity;
  for (const { position, size } of parts) {
    min = Math.min(min, position[axis] - size[axis] / 2);
    max = Math.max(max, position[axis] + size[axis] / 2);
  }
  return { min, max };
}

/**
 * 함께 옮길 때 이동 손잡이를 둘 자리. 블록들의 한가운데다.
 * 손잡이는 간격에 맞는 자리로만 움직인다. 처음부터 그 자리에 두어야 블록들이 간격만큼씩 움직인다.
 */
export function centerOf(parts) {
  return [0, 1, 2].map((axis) => {
    const { min, max } = range(parts, axis);
    return Math.round((min + max) / 2 / SNAP) * SNAP;
  });
}

export function moveAll(parts, delta) {
  for (const part of parts)
    part.position = part.position.map((v, axis) => round(v + delta[axis]));
}

/** 복제한 블록들을 원래 것과 겹치지 않게 옆(+x)으로 옮길 거리. 블록끼리의 간격은 그대로 둔다 */
export function copyDistance(parts) {
  const { min, max } = range(parts, 0);
  return round(max - min) + 1;
}

/** @returns 모든 블록의 값이 같으면 그 값, 하나라도 다르면 null */
export function sharedValue(parts, read) {
  const first = read(parts[0]);
  return parts.every((part) => read(part) === first) ? first : null;
}
