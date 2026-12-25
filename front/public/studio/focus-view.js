// 고른 블록이 화면 가운데에 알맞은 크기로 보이게 카메라를 둘 자리의 계산. 화면(DOM)과 Three.js 를 모르는 부분이라 editor.js 에서 떼어 놓았다.
import { range } from "./multi-edit.js";

const MARGIN = 1.2; // 화면 가장자리에 딱 붙지 않게 남기는 여유
const MIN_RADIUS = 3; // 이보다 작은 블록도 이 크기로 보고 맞춘다. 너무 가까이 가면 둘레가 보이지 않는다

/** 블록들이 차지하는 범위의 한가운데와, 축마다 그 절반 길이 */
function boundsOf(parts) {
  const ranges = [0, 1, 2].map((axis) => range(parts, axis));
  return {
    center: ranges.map(({ min, max }) => (min + max) / 2),
    half: ranges.map(({ min, max }) => (max - min) / 2),
  };
}

/**
 * 3D: 보는 방향은 그대로 두고 거리만 맞춘다.
 * @param forward 카메라가 보는 방향 (길이 1)
 * @param camera fov(세로, 도), aspect, far
 * @returns {{ target: number[], position: number[] }} 바라볼 자리와 카메라를 둘 자리
 */
export function focus3d(parts, forward, { fov, aspect, far }) {
  const { center, half } = boundsOf(parts);
  const halfV = (fov * Math.PI) / 360;
  const halfH = Math.atan(Math.tan(halfV) * aspect);
  const radius = Math.max(MIN_RADIUS, Math.hypot(...half));
  const fit = (radius * MARGIN) / Math.sin(Math.min(halfV, halfH));

  // far 보다 먼 곳은 그려지지 않는다. 블록의 뒤쪽 끝까지 far 안에 들게 다가가되, 블록 속으로 들어가거나 멀리 흩어진 블록들 사이의 빈 곳을 바짝 확대하지는 않는다
  const depth = half.reduce((sum, h, i) => sum + h * Math.abs(forward[i]), 0);
  const surface = Math.min(...half.map((h, i) => h / Math.abs(forward[i])));
  const distance = Math.min(
    fit,
    Math.max(far - depth, surface * MARGIN, far / 2),
    far * 0.9, // 아주 멀리 흩어진 블록들은 한 화면에 담을 수 없다. 가운데라도 far 안에 둔다
  );
  return {
    target: center,
    position: center.map((v, i) => v - forward[i] * distance),
  };
}

/**
 * 2D: 가운데로 옮기고 zoom 을 맞춘다.
 * @param view zoom 이 1일 때 화면에 보이는 가로·세로 길이
 */
export function focus2d(parts, { width, height }) {
  const { center, half } = boundsOf(parts);
  const [halfW, halfH] = half.map((h) => Math.max(MIN_RADIUS, h) * MARGIN);
  return {
    x: center[0],
    y: center[1],
    zoom: Math.min(width / 2 / halfW, height / 2 / halfH),
  };
}
