// 캐릭터의 크기(배)를 바꿀 때 블록에 끼지 않는 자리를 찾는다. 크기는 스크립트가 player.scale로 정한다.
import { PLAYER_HALF, overlaps } from "../../../public/studio/physics.js";
import type { Part, Vec3 } from "./messages";

/** 그 크기에서 캐릭터 상자의 반 크기 */
export const halfOf = (scale: number) => PLAYER_HALF.map((v) => v * scale);

/** 크기가 바뀔 때 발을 그대로 두려면 중심이 올라가야 하는 높이 */
export const liftOf = (from: number, to: number) =>
  PLAYER_HALF[1] * (to - from);

/**
 * 크기를 바꾼 뒤의 자리. 발의 높이는 그대로 둔다. 옆이 막혔으면 막히지 않은 쪽으로 비켜선다.
 * 천장이 낮은 것처럼 들어갈 자리가 없으면 null
 */
export function placeResized(
  pos: Vec3,
  from: number,
  to: number,
  parts: Iterable<Part>,
  lockZ: boolean,
): Vec3 | null {
  const [x, y, z] = pos;
  const top = y + liftOf(from, to);
  // 작아지면 원래 있던 상자 안이라 새로 부딪힐 것이 없다
  if (to <= from) return [x, top, z];

  const half = halfOf(to);
  const solids = [...parts].filter((part) => part.canCollide !== false);
  const [dx, , dz] = halfOf(to - from);
  // 커진 만큼만 비켜서므로 새 상자는 늘 원래 상자를 품는다. 얇은 벽을 넘어가지 않는다
  const shiftsX = [0, dx, -dx];
  const shiftsZ = lockZ ? [0] : [0, dz, -dz];
  for (const sz of shiftsZ)
    for (const sx of shiftsX) {
      const at: Vec3 = [x + sx, top, z + sz];
      if (!solids.some((part) => overlaps(at, part, half))) return at;
    }
  return null;
}

/** 순간이동한 자리에서 블록에 끼었는지. 서버(Room.teleport)도 같은 규칙을 쓴다. 서버가 반올림한 만큼 살짝 겹친 것은 끼인 것이 아니다 */
export function isStuck(pos: Vec3, scale: number, parts: Iterable<Part>) {
  const half = halfOf(scale).map((v) => v - 0.01);
  return [...parts].some(
    (part) => part.canCollide !== false && overlaps(pos, part, half),
  );
}
