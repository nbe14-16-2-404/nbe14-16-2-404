// 고른 블록들을 한 줄로 맞추고 같은 간격으로 벌리는 계산. 화면(DOM)과 Three.js 를 모르는 부분이라 editor.js 에서 떼어 놓았다.
import { range } from "./multi-edit.js";
import { clampPosition } from "./part-limits.js";

const MIN_STEP = 0.01; // 자리는 이 단위로 반올림한다
const EPSILON = 1e-6; // 소수 계산의 오차. 이만큼 다른 것은 같은 자리로 본다

/** 반올림한 자리가 처음 범위를 넘으면 다시 누를 때마다 조금씩 밀린다. 작은 쪽은 올리고 큰 쪽은 내려 범위 안에 둔다 */
const rounders = {
  min: (v) => Math.ceil(v * 100 - EPSILON) / 100,
  center: (v) => Math.round(v * 100) / 100,
  max: (v) => Math.floor(v * 100 + EPSILON) / 100,
};

/** 이미 그 자리에 있는 블록은 반올림도 하지 않고 그대로 둔다. @returns 옮겼으면 true */
function moveTo(part, axis, target, round = rounders.center) {
  const before = part.position[axis];
  if (Math.abs(target - before) < EPSILON) return false;
  const after = clampPosition(round(target));
  if (after === before) return false;
  part.position = part.position.map((v, i) => (i === axis ? after : v));
  return true;
}

/**
 * 고른 블록 전체를 감싸는 상자의 한쪽 끝이나 가운데에 맞춘다.
 * @param side "min"(값이 작은 쪽 끝) | "center" | "max"(값이 큰 쪽 끝)
 * @returns 하나라도 옮겼으면 true
 */
export function align(parts, axis, side) {
  const { min, max } = range(parts, axis);
  const targetOf = {
    min: (half) => min + half,
    center: () => (min + max) / 2,
    max: (half) => max - half,
  }[side];
  const targets = parts.map((part) => targetOf(part.size[axis] / 2));
  return parts
    .map((part, i) => moveTo(part, axis, targets[i], rounders[side]))
    .includes(true);
}

/**
 * 양 끝 블록은 두고 사이의 블록만 옮겨 빈 간격을 같게 한다. 조금 겹치면 겹친 길이가 같아진다.
 * @returns 하나라도 옮겼으면 true
 */
export function spread(parts, axis) {
  if (parts.length < 3) return false;
  const at = (part) => part.position[axis];
  const half = (part) => part.size[axis] / 2;
  // 자리가 같으면 크기와 id 로 순서를 정한다. 고른 순서에 따라 결과가 달라지지 않게
  const sorted = [...parts].sort(
    (a, b) => at(a) - at(b) || half(a) - half(b) || (a.id < b.id ? -1 : 1),
  );
  const first = sorted[0];
  const last = sorted.at(-1);
  const middle = sorted.slice(1, -1);

  const empty =
    at(last) -
    half(last) -
    (at(first) + half(first)) -
    middle.reduce((sum, part) => sum + part.size[axis], 0);
  const gap = empty / (sorted.length - 1);
  // 이웃한 두 블록의 중심 사이의 거리
  let steps = sorted
    .slice(1)
    .map((part, i) => half(sorted[i]) + gap + half(part));
  // 많이 겹치면 겹친 길이를 맞추다 순서가 뒤바뀌고 양 끝 밖으로 나간다. 그때는 중심 사이의 거리를 같게 한다
  if (steps.some((step) => step < MIN_STEP))
    steps = steps.map(() => (at(last) - at(first)) / steps.length);

  let target = at(first);
  return middle
    .map((part, i) => moveTo(part, axis, (target += steps[i])))
    .includes(true);
}
