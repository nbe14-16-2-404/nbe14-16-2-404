// 스크립트가 옮긴 블록을 부드럽게 보여 준다.
// 서버는 바뀐 위치를 초당 20번까지만 보내므로, 받은 대로 그리면 뚝뚝 끊긴다. 받은 자리까지 조금씩 옮겨 간다.
// 충돌도 화면에 보이는 자리로 계산하게 SceneView.parts의 위치를 함께 바꾼다.
import { PLAYER_HALF, moveAndCollide } from "../../../public/studio/physics.js";
import type { Part, Riding, Vec3 } from "./messages";

// 한 번에 이보다 멀리 옮기면 순간이동으로 보고 바로 옮긴다. 서버도 이 값으로 닿은 면을 정하므로 TouchDetector.MAX_PART_STEP 과 같아야 한다.
const MAX_SLIDE_DISTANCE = 8;
// 처음 움직이거나 한참 쉬었다 움직일 때 어림하는 간격(ms)
const FIRST_INTERVAL = 100;
// 스크립트가 블록을 옮기는 간격으로 볼 범위(ms). 서버 틱(50ms)보다 짧을 수는 없다.
const MIN_INTERVAL = 50;
const MAX_INTERVAL = 250;
// 다음 위치가 조금 늦게 와도 멈칫하지 않게, 간격보다 조금 길게 옮긴다.
const SLIDE_RATIO = 1.25;

type Motion = {
  from: Vec3;
  to: Vec3;
  startedAt: number;
  /** 옮기는 간격의 평균. 간격이 들쭉날쭉해도 속도가 고르게 */
  interval: number;
};

/** 이번 프레임에 움직인 블록과 움직인 만큼 */
export type MovedPart = { part: Part; delta: Vec3 };

/** SceneView에서 쓰는 부분만. 테스트에서 3D 화면 없이 확인하려고 나눴다 */
type PartView = {
  parts: Map<string, Part>;
  upsertPart: (part: Part) => unknown;
  movePart: (id: string, position: Vec3) => void;
};

export class PartMotion {
  private readonly view: PartView;
  private readonly motions = new Map<string, Motion>();
  private readonly moving = new Set<string>();
  /**
   * 내 캐릭터를 누르고 있는 블록. 바닥과 천장 사이처럼 밀려날 자리가 없을 때다. 겹쳐 있는 동안에는 통과한다.
   * 부딪히는 것으로 두면 걷는 순간 블록 끝으로 튀거나 블록 꼭대기로 올라간다.
   */
  readonly pressing = new Set<string>();

  constructor(view: PartView) {
    this.view = view;
  }

  /** 서버가 보낸 블록을 반영한다. 색 같은 것은 바로 바꾸고, 위치는 advance()가 조금씩 옮긴다 */
  update(part: Part, now: number) {
    const shown = this.view.parts.get(part.id);
    const motion = this.motions.get(part.id);
    const last = motion?.to ?? shown?.position;
    const distance = last ? distanceOf(last, part.position) : 0;

    // 크기가 함께 바뀌면 바로 옮긴다. 크기만 먼저 바뀌면 붙어 있던 블록끼리 벌어져 보인다.
    if (
      !shown ||
      distance > MAX_SLIDE_DISTANCE ||
      part.size.some((v, i) => v !== shown.size[i])
    ) {
      this.remove(part.id);
      this.view.upsertPart(part);
      return;
    }

    this.view.upsertPart({ ...part, position: shown.position });
    if (distance === 0) return;

    this.motions.set(part.id, {
      // 마지막 프레임 뒤로 흐른 시간만큼 더 간 자리부터. 그러지 않으면 새로 받을 때마다 멈칫한다.
      from: motion ? positionAt(motion, now) : shown.position,
      to: part.position,
      startedAt: now,
      interval: nextInterval(motion, now),
    });
    this.moving.add(part.id);
  }

  remove(id: string) {
    this.motions.delete(id);
    this.moving.delete(id);
  }

  isMoving(id: string) {
    return this.moving.has(id);
  }

  /** 매 프레임 부른다. 움직이는 블록을 지금 있어야 할 자리로 옮긴다 */
  advance(now: number) {
    const moved: MovedPart[] = [];
    for (const id of this.moving) {
      const motion = this.motions.get(id)!;
      const part = this.view.parts.get(id)!;
      const before = part.position;
      const position = positionAt(motion, now);
      this.view.movePart(id, position);
      if (position === motion.to) this.moving.delete(id);
      moved.push({
        part,
        delta: position.map((v, i) => v - before[i]) as Vec3,
      });
    }
    return moved;
  }
}

/** 그때 있어야 할 자리. 다 갔으면 to를 그대로 돌려준다 */
function positionAt({ from, to, startedAt, interval }: Motion, now: number) {
  const t = Math.max(0, now - startedAt) / (interval * SLIDE_RATIO);
  return t >= 1 ? to : (from.map((v, i) => v + (to[i] - v) * t) as Vec3);
}

function nextInterval(motion: Motion | undefined, now: number) {
  const gap = motion ? now - motion.startedAt : Infinity;
  if (!motion || gap > MAX_INTERVAL * 2) return FIRST_INTERVAL;
  const measured = Math.min(MAX_INTERVAL, Math.max(MIN_INTERVAL, gap));
  return motion.interval * 0.7 + measured * 0.3;
}

const distanceOf = (a: Vec3, b: Vec3) =>
  Math.hypot(...a.map((v, i) => v - b[i]));

/** 움직이는 블록을 옮기고 캐릭터도 맞춰 옮긴다. 밟고 있던 블록과는 함께 가고, 옆에서 온 블록에는 밀려난다 */
export function moveWithParts(
  pos: Vec3,
  grounded: boolean,
  motion: PartMotion,
  partsById: Map<string, Part>,
  now: number,
  lockZ: boolean,
  half: readonly number[] = PLAYER_HALF,
) {
  // 블록을 옮기기 전에 찾아야 한다. 옮긴 뒤에는 발판이 이미 발밑에 없을 수 있다.
  const ground = grounded
    ? partUnder(pos, solidParts(motion, partsById), half)
    : null;
  // 순간이동해 온 자리에 이미 겹쳐 있던 블록은 누른 것이 아니다. 내려가는 발판 위로 오면 화면의 발판이 서버보다 늦어 살짝 파묻힌 채 시작한다.
  const alreadyInside = new Set(
    [...partsById.values()].filter((part) => isInside(pos, part, half)),
  );
  const moved = motion.advance(now);
  const parts = [...partsById.values()];

  const before = [...pos];
  const ride = moved.find(({ part }) => part === ground);
  if (ride) carry(pos, ride.delta, parts, lockZ, half);
  const carried = pos.map((v, i) => v - before[i]);

  for (const { part, delta } of moved) {
    if (motion.pressing.has(part.id)) continue;
    // 실려 간 캐릭터가 보기에 다가온 거리. 발판과 벽이 마주 오면 둘을 합친 만큼 파고든다.
    const approach = delta.map((v, i) => v - carried[i]) as Vec3;
    if (part !== ground)
      push(pos, { part, delta: approach }, parts, lockZ, half);
    // 밀려나고도 겹쳐 있으면 막혀서 더 갈 곳이 없는 것이다. 밟고 있던 발판도 천장에 막히면 캐릭터를 파고든다.
    if (
      part.canCollide !== false &&
      !alreadyInside.has(part) &&
      isInside(pos, part, half)
    )
      motion.pressing.add(part.id);
  }
  for (const part of alreadyInside)
    if (!motion.pressing.has(part.id)) liftOnto(pos, part, parts, half);
  for (const id of motion.pressing) {
    const part = partsById.get(id);
    if (!part || !isInside(pos, part, half)) motion.pressing.delete(id);
  }
}

/**
 * 블록의 위쪽에 파묻혀 있으면 윗면에 올려놓는다. 그대로 두면 걷는 순간 충돌 계산이 옆면에 부딪힌 것으로 보고 블록 끝으로 옮긴다.
 * 올라간 자리가 막혀 있으면 그대로 둔다.
 */
function liftOnto(
  pos: Vec3,
  part: Part,
  parts: Part[],
  half: readonly number[],
) {
  if (part.canCollide === false || pos[1] <= part.position[1]) return;
  if (!isInside(pos, part, half)) return;
  const top = part.position[1] + part.size[1] / 2 + half[1] + 1e-4;
  const above: Vec3 = [pos[0], top, pos[2]];
  const isBlocked = parts.some(
    (other) => other.canCollide !== false && isInside(above, other, half),
  );
  if (!isBlocked) pos[1] = top;
}

/** 내 캐릭터가 부딪히는 블록. 지금 누르고 있는 블록은 뺀다 */
export const solidParts = (motion: PartMotion, parts: Map<string, Part>) =>
  [...parts.values()].filter(({ id }) => !motion.pressing.has(id));

const isInside = (pos: Vec3, part: Part, half: readonly number[]) =>
  [0, 1, 2].every((i) => overlapLength(pos, part, i, half) > 0);

/** 캐릭터가 밟고 있는 블록. 여러 개에 걸쳐 있으면 가장 많이 밟은 것 */
export function partUnder(
  pos: Vec3,
  parts: Iterable<Part>,
  half: readonly number[] = PLAYER_HALF,
) {
  let best: Part | null = null;
  let bestArea = 0;
  for (const part of parts) {
    if (part.canCollide === false) continue;
    const top = part.position[1] + part.size[1] / 2;
    if (Math.abs(pos[1] - half[1] - top) > 0.05) continue;
    const [w, d] = [0, 2].map((i) => overlapLength(pos, part, i, half));
    if (w > 0 && d > 0 && w * d > bestArea) {
      best = part;
      bestArea = w * d;
    }
  }
  return best;
}

const overlapLength = (
  pos: Vec3,
  part: Part,
  i: number,
  half: readonly number[],
) =>
  Math.min(pos[i] + half[i], part.position[i] + part.size[i] / 2) -
  Math.max(pos[i] - half[i], part.position[i] - part.size[i] / 2);

/** 밟고 있던 블록이 움직인 만큼 캐릭터도 옮긴다. 벽에 막히면 거기서 멈춘다 */
export function carry(
  pos: Vec3,
  delta: Vec3,
  parts: Iterable<Part>,
  lockZ: boolean,
  half: readonly number[] = PLAYER_HALF,
) {
  // 이미 겹친 블록은 뺀다. 발판과 함께 온 난간이 캐릭터보다 먼저 옮겨져 겹친 것이라, 부딪히면 난간 반대쪽으로 밀려난다.
  const others = [...parts].filter((part) => !isInside(pos, part, half));
  moveAndCollide(pos, [...delta], 1, others, lockZ, half);
}

/**
 * 다가온 블록이 캐릭터를 파고들었으면 가던 쪽으로 밀어낸다. 겹친 채로 두면 충돌 계산이 틀린다.
 * 옆에서 온 블록은 꼭대기로 올려 버리고, 아래나 위에서 온 블록은 걷는 순간 옆면에 부딪힌 것으로 보고 블록 끝으로 옮긴다.
 */
export function push(
  pos: Vec3,
  { part, delta }: MovedPart,
  parts: Iterable<Part>,
  lockZ: boolean,
  half: readonly number[] = PLAYER_HALF,
) {
  if (part.canCollide === false) return;
  if (!isInside(pos, part, half)) return;
  for (const i of lockZ ? [0, 1] : [0, 2, 1]) {
    const depth = overlapLength(pos, part, i, half);
    // 움직인 것보다 깊이 겹쳤으면 이 방향에서 온 블록이 아니다. 1e-6은 소수 계산 오차만큼의 여유다.
    if (delta[i] === 0 || depth > Math.abs(delta[i]) + 1e-6) continue;
    const out: Vec3 = [0, 0, 0];
    out[i] = Math.sign(delta[i]) * (depth + 1e-4);
    return carry(pos, out, parts, lockZ, half);
  }
}

// 다른 플레이어의 위치는 서버를 거쳐 늦게 온다. 그대로 그리면 그사이 발판이 움직인 만큼 뒤처지므로, 발판에 탔으면 발판에서 본 자리로 그린다.

/** 내 캐릭터가 움직이는 발판 위에 서 있으면 서버에 알릴 값. 아니면 undefined */
export function ridingOf(
  pos: Vec3,
  grounded: boolean,
  motion: PartMotion,
  parts: Map<string, Part>,
  half: readonly number[] = PLAYER_HALF,
): Riding | undefined {
  const ground = grounded
    ? partUnder(pos, solidParts(motion, parts), half)
    : null;
  if (!ground || !motion.isMoving(ground.id)) return undefined;
  const offset = pos.map(
    (v, i) => Math.round((v - ground.position[i]) * 1000) / 1000,
  ) as Vec3;
  return { id: ground.id, o: offset };
}

/** 다른 플레이어의 화면 위치. 매 프레임 서버가 보낸 자리로 조금씩 다가간다 */
export class Follower {
  private target: Vec3;
  private riding: Riding | undefined;
  /** 지난 프레임에 타고 있던 발판과 그 자리 */
  private lastGround: { id: string; position: Vec3 } | null = null;
  pos: Vec3;

  constructor(pos: Vec3) {
    this.pos = [...pos];
    this.target = pos;
  }

  receive(target: Vec3, riding: Riding | undefined) {
    this.target = target;
    this.riding = riding;
  }

  /** 캐릭터의 크기가 바뀌었다. 새 중심까지 천천히 옮기면 그동안 발이 땅에 묻히므로 바로 옮긴다 */
  lift(height: number) {
    this.pos[1] += height;
  }

  /** 움직이는 발판에 서 있는지. 마지막 advance 때를 기준으로 한다 */
  get isRiding() {
    return this.lastGround !== null;
  }

  /**
   * @param ratio 남은 거리 중 이번 프레임에 갈 비율 (0~1)
   * @returns 이번 프레임에 스스로 움직인 만큼. 발판이 실어 나른 만큼은 들어 있지 않다
   */
  advance(parts: Map<string, Part>, ratio: number): Vec3 {
    const ground = this.riding && parts.get(this.riding.id);
    if (ground && this.lastGround?.id === ground.id) {
      const last = this.lastGround.position;
      const delta = ground.position.map((v, i) => v - last[i]);
      // 순간이동한 발판은 타고 있던 사람을 싣고 가지 않는다
      if (Math.hypot(...delta) <= MAX_SLIDE_DISTANCE)
        this.pos = this.pos.map((v, i) => v + delta[i]) as Vec3;
    }
    this.lastGround = ground
      ? { id: ground.id, position: [...ground.position] }
      : null;

    const goal = ground
      ? ground.position.map((v, i) => v + this.riding!.o[i])
      : this.target;
    const moved = this.pos.map((v, i) => (goal[i] - v) * ratio) as Vec3;
    this.pos = this.pos.map((v, i) => v + moved[i]) as Vec3;
    return moved;
  }
}
