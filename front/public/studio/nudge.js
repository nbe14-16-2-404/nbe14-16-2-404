// 화살표 키와 손잡이로 블록을 간격만큼씩 옮기고 키우는 계산. 화면(DOM)과 Three.js 를 모르는 부분이라 editor.js 에서 떼어 놓았다.
import { MAX_SIZE, MIN_SIZE } from "./part-limits.js";

const STEPS = [0.1, 0.5, 1, 5]; // editor.html 의 #step 과 같다

const round = (v) => Math.round(v * 100) / 100;

/** 브라우저에 기억해 둔 간격. 없거나 고를 수 없는 값이면 0.5 */
export const readStep = (saved) =>
  STEPS.includes(Number(saved)) ? Number(saved) : 0.5;

/**
 * 손잡이를 from 에서 to 까지 끌었을 때 옮길 거리.
 * 자리가 아니라 거리를 간격에 맞춘다. 자리를 맞추면 간격 5에서 3에 있던 블록이 잡자마자 5로 튄다.
 */
export const dragDelta = (from, to, step) =>
  to.map((v, axis) => round(Math.round((v - from[axis]) / step) * step));

/** 크기를 from 에서 to 로 바꿀 때의 크기. 처음 크기에서 간격만큼씩 바뀌고, 최소 크기보다 작아지거나 최대 크기보다 커지기 전에 멈춘다 */
export function dragSize(from, to, step) {
  return to.map((v, axis) => {
    // 나눈 값의 소수 오차 때문에 한 칸 먼저 멈추지 않게 조금 뺀다
    const min = Math.ceil((MIN_SIZE - from[axis]) / step - 1e-6);
    const max = Math.floor((MAX_SIZE - from[axis]) / step + 1e-6);
    const count = Math.min(
      max,
      Math.max(min, Math.round((v - from[axis]) / step)),
    );
    return round(from[axis] + count * step);
  });
}

/**
 * 크기 손잡이의 가운데를 끌었을 때의 크기. 가장 긴 변의 양 끝이 마우스를 따라오도록 모든 변을 같은 비율로 바꾼다.
 * 가장 긴 변만 간격에 맞춘다. 변마다 맞추면 간격이 클 때 얇은 변은 그대로여서 비율이 깨진다.
 * @param distance 마우스를 옮긴 거리. 줄이는 쪽이면 음수
 */
export function dragSizeEvenly(from, distance, step) {
  const longest = Math.max(...from);
  const [resized] = dragSize([longest], [longest + 2 * distance], step);
  return from.map((v) => Math.max(MIN_SIZE, round((v * resized) / longest)));
}

/**
 * 한 축이나 두 축의 크기 손잡이를 끌었을 때의 크기. 잡은 쪽 면이 마우스를 따라온다.
 * @param axis 잡은 손잡이의 축. "X", "XY" 등
 * @param start 누른 곳. 블록 중심에서 잰 [x, y, z]
 * @param end 지금 마우스가 있는 곳
 */
export function dragSizeByAxis(from, axis, start, end, step) {
  const to = from.map((v, i) => {
    if (!axis.includes("XYZ"[i])) return v;
    const outward = start[i] < 0 ? -1 : 1; // 중심에서 멀어지는 쪽으로 끌면 커진다
    return v + 2 * outward * (end[i] - start[i]);
  });
  return dragSize(from, to, step);
}

/**
 * 누른 키만큼 옮길 거리 [x, y, z]. 옮기는 키가 아니면 null.
 * 3D 의 화살표는 바닥(x, z)에서, 화면에서 보이는 방향에 가장 가까운 축으로 옮긴다.
 * @param step 고른 간격. isBig(Shift)이면 그 10배
 * @param right 카메라의 오른쪽 방향. 보는 방향과 달리 바로 위에서 내려다볼 때도 늘 바닥과 나란하다
 */
export function nudgeDelta(key, { dimension, right, step, isBig }) {
  const distance = isBig ? step * 10 : step;
  const along = (axis, sign) =>
    [0, 1, 2].map((i) => (i === axis ? sign * distance : 0));

  if (dimension === "2d")
    return (
      {
        ArrowLeft: along(0, -1),
        ArrowRight: along(0, 1),
        ArrowDown: along(1, -1),
        ArrowUp: along(1, 1),
      }[key] ?? null
    );

  const [x, , z] = right;
  const isRightX = Math.abs(x) >= Math.abs(z);
  const sign = Math.sign(isRightX ? x : z) || 1;
  // 화면 안쪽은 오른쪽에서 직각으로 돌린 축이다. 따로 고르면 비스듬히 볼 때 → 와 ↑ 가 같은 축이 될 수 있다
  const [rightAxis, inAxis, inSign] = isRightX ? [0, 2, -sign] : [2, 0, sign];
  return (
    {
      ArrowLeft: along(rightAxis, -sign),
      ArrowRight: along(rightAxis, sign),
      ArrowDown: along(inAxis, -inSign),
      ArrowUp: along(inAxis, inSign),
      PageDown: along(1, -1),
      PageUp: along(1, 1),
    }[key] ?? null
  );
}
