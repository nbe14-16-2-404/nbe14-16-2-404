// 내 캐릭터의 이동 계산. 입력 지연이 없게 서버를 기다리지 않고 이 화면에서 바로 움직인다.
import {
  GRAVITY,
  JUMP_SPEED,
  WALK_SPEED,
  moveAndCollide,
} from "../../../public/studio/physics.js";
import type { Part, Vec3 } from "./messages";
import { halfOf, isStuck, placeResized } from "./playerSize";

// variableJump일 때 Space를 떼면 올라가는 속도를 뛰는 힘의 이 비율까지 줄인다
const JUMP_CUT_RATIO = 0.4;

export type MyMovement = {
  pos: Vec3;
  vel: Vec3;
  grounded: boolean;
  walkSpeed: number;
  jumpPower: number;
  variableJump: boolean;
  /** Space를 떼고 있으면 이보다 빠르게 올라가지 못한다. 직접 뛴 점프가 아니면 Infinity */
  cutSpeed: number;
  /** 다음 프레임에 튕겨 오를 힘. 없으면 0 */
  launch: number;
  /** 스크립트가 정한 크기. 자리가 없으면 bodyScale이 아직 따라가지 못한다 */
  scale: number;
  /** 지금 크기 */
  bodyScale: number;
  yaw: number;
};

export const startMovement = (pos: Vec3): MyMovement => ({
  pos: [...pos],
  vel: [0, 0, 0],
  grounded: false,
  walkSpeed: WALK_SPEED,
  jumpPower: JUMP_SPEED,
  variableJump: false,
  cutSpeed: Infinity,
  launch: 0,
  scale: 1,
  bodyScale: 1,
  yaw: 0,
});

/** 서버가 정한 자리로 옮긴다 */
export function teleport(me: MyMovement, pos: Vec3, parts: Iterable<Part>) {
  me.pos = [...pos];
  me.vel = [0, 0, 0];
  me.launch = 0;
  // 커진 몸이 들어갈 수 없는 자리면 처음 크기로 놓고, 자리를 찾아 다시 키운다
  if (me.bodyScale > 1 && isStuck(me.pos, me.bodyScale, parts))
    me.bodyScale = 1;
}

/** 스크립트가 정한 크기로 바꾼다. 자리가 없으면 그대로 두고 다음 프레임에 다시 본다 */
export function resizeMe(me: MyMovement, parts: Iterable<Part>, is2d: boolean) {
  if (me.scale === me.bodyScale) return;
  const pos = placeResized(me.pos, me.bodyScale, me.scale, parts, is2d);
  if (!pos) return;
  me.pos = pos;
  me.bodyScale = me.scale;
}

/**
 * 누르고 있는 키대로 dt(초)만큼 움직인다.
 * @param keys 누르고 있는 키의 KeyboardEvent.code
 * @param camYaw 카메라의 방향. 3D에서는 카메라가 보는 쪽이 앞이다
 * @param solids 부딪히는 블록
 */
export function stepMe(
  me: MyMovement,
  keys: ReadonlySet<string>,
  camYaw: number,
  solids: Part[],
  is2d: boolean,
  dt: number,
) {
  /** a를 누르면 1, b를 누르면 -1, 둘 다면 0 */
  const axis = (a: string[], b: string[]) =>
    Number(a.some((c) => keys.has(c))) - Number(b.some((c) => keys.has(c)));

  const right = axis(["KeyD", "ArrowRight"], ["KeyA", "ArrowLeft"]);
  let ix = right;
  let iz = 0;
  if (!is2d) {
    // 카메라 기준 앞/오른쪽 방향으로 바꾼다
    const fwd = axis(["KeyW", "ArrowUp"], ["KeyS", "ArrowDown"]);
    ix = -Math.sin(camYaw) * fwd + Math.cos(camYaw) * right;
    iz = -Math.cos(camYaw) * fwd - Math.sin(camYaw) * right;
    const len = Math.hypot(ix, iz);
    if (len > 1) {
      ix /= len;
      iz /= len;
    }
  }
  me.vel[0] = ix * me.walkSpeed;
  me.vel[2] = iz * me.walkSpeed;
  if (ix !== 0 || iz !== 0) me.yaw = Math.atan2(-ix, -iz);
  if (me.launch > 0) {
    me.vel[1] = me.launch;
    me.launch = 0;
    me.cutSpeed = Infinity;
  } else if (keys.has("Space") && me.grounded) {
    me.vel[1] = me.jumpPower;
    me.cutSpeed = me.variableJump ? me.jumpPower * JUMP_CUT_RATIO : Infinity;
  } else if (!keys.has("Space")) {
    me.vel[1] = Math.min(me.vel[1], me.cutSpeed);
  }
  me.vel[1] = Math.max(-80, me.vel[1] - GRAVITY * dt);

  const half = halfOf(me.bodyScale);
  me.grounded = moveAndCollide(me.pos, me.vel, dt, solids, is2d, half);
}
