// 움직이는 블록을 부드럽게 옮기고 캐릭터를 싣고 가는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { moveAndCollide } from "../../public/studio/physics.js";
import {
  PartMotion,
  carry,
  moveWithParts,
  partUnder,
  push,
  solidParts,
} from "../../src/domain/play/partMotion.ts";

const part = (id, position, size = [4, 1, 4], more = {}) => ({
  id,
  position,
  size,
  color: "#ffffff",
  ...more,
});

/** 3D 화면 대신 블록 위치만 들고 있는다 */
function start(...parts) {
  const view = {
    parts: new Map(parts.map((p) => [p.id, p])),
    upsertPart: (p) => view.parts.set(p.id, p),
    movePart: (id, position) => (view.parts.get(id).position = position),
  };
  return {
    view,
    motion: new PartMotion(view),
    x: () => view.parts.get("a").position[0],
  };
}

test("일정하게 옮기는 블록은 멈칫하지 않고 고르게 움직인다", () => {
  const { motion, x } = start(part("a", [0, 0, 0]));
  const steps = [];
  let before = 0;
  // 50ms마다 0.5씩 옮기는데, 도착은 10ms까지 들쭉날쭉하다. 화면은 16ms마다 그린다.
  const arrivals = Array.from({ length: 60 }, (_, i) => i * 50 + (i % 3) * 5);
  let next = 0;
  for (let now = 0; now < 2900; now += 16) {
    while (arrivals[next] <= now) {
      motion.update(part("a", [(next + 1) * 0.5, 0, 0]), arrivals[next]);
      next++;
    }
    motion.advance(now);
    if (now > 1000) steps.push(x() - before);
    before = x();
  }

  // 16ms에 0.16쯤이다. 받은 대로 그리면 0과 0.5를 오간다.
  assert.ok(Math.min(...steps) > 0.1, `가장 느릴 때 ${Math.min(...steps)}`);
  assert.ok(Math.max(...steps) < 0.24, `가장 빠를 때 ${Math.max(...steps)}`);
});

test("멈춘 블록은 서버가 보낸 자리에 정확히 선다", () => {
  const { motion, x } = start(part("a", [0, 0, 0]));
  motion.update(part("a", [1.23, 0, 0]), 0);
  motion.advance(60);
  assert.ok(x() > 0 && x() < 1.23);
  motion.advance(1000);
  assert.equal(x(), 1.23);
});

test("움직이는 중에 색만 바뀌면 자리는 그대로 이어서 간다", () => {
  const { view, motion, x } = start(part("a", [0, 0, 0]));
  motion.update(part("a", [1, 0, 0]), 0);
  motion.advance(50);
  const shown = x();
  motion.update({ ...part("a", [1, 0, 0]), color: "#ff0000" }, 50);
  assert.equal(x(), shown);
  assert.equal(view.parts.get("a").color, "#ff0000");
  motion.advance(1000);
  assert.equal(x(), 1);
});

test("멀리 옮기거나 크기가 함께 바뀌면 바로 옮긴다", () => {
  const { motion, x } = start(part("a", [0, 0, 0]));
  motion.update(part("a", [1, 0, 0]), 0);
  motion.update(part("a", [50, 0, 0]), 10);
  assert.equal(x(), 50);
  motion.update(part("a", [51, 0, 0], [6, 1, 4]), 60);
  assert.equal(x(), 51);
  // 앞서 움직이던 것이 남아 되돌리면 안 된다
  motion.advance(1000);
  assert.equal(x(), 51);
});

test("밟고 있는 블록은 가장 많이 밟은 것이다", () => {
  const left = part("left", [-2, 0, 0]);
  const right = part("right", [2, 0, 0]);
  const ghost = part("ghost", [0, 0, 0], [4, 1, 4], { canCollide: false });
  const under = (x, y) => partUnder([x, y, 0], [ghost, left, right])?.id;

  assert.equal(under(0.5, 2.5001), "right");
  assert.equal(under(-0.5, 2.5001), "left");
  assert.equal(under(0, 3.5), undefined);
  assert.equal(under(9, 2.5001), undefined);
});

test("발판이 움직인 만큼 싣고 가고, 벽에 막히면 멈춘다", () => {
  const parts = [part("a", [1, 0, 0]), part("wall", [5, 3, 0], [1, 6, 4])];
  const pos = [0, 2.5001, 0];
  carry(pos, [1, 0.5, 0.5], parts, false);
  assert.deepEqual(
    pos.map((v) => +v.toFixed(3)),
    [1, 3, 0.5],
  );
  carry(pos, [6, 0, 0], parts, false);
  assert.ok(pos[0] < 3.5 && pos[0] > 3.4);
});

test("발판과 함께 움직이는 난간에 붙어 서 있어도 뚫고 밀려나지 않는다", () => {
  // 난간(두께 1)이 먼저 옮겨져 캐릭터와 겹친 상태에서 싣고 간다
  const pos = [-0.4999, 2.5001, 0];
  const parts = [
    part("floor", [1.2, 0, 0], [8, 1, 8]),
    part("rail", [-0.8, 2.5, 0], [1, 4, 8]),
  ];
  carry(pos, [1.2, 0, 0], parts, false);
  assert.equal(pos[0].toFixed(2), "0.70");
});

test("옆에서 다가온 벽은 가던 쪽으로 밀어내고, 뒤가 막혀 있으면 벽까지만 민다", () => {
  const floor = part("floor", [0, -0.5, 0], [100, 1, 100]);
  const wall = part("wall", [1.4, 10, 0], [1, 20, 4]);
  const moved = { part: wall, delta: [-0.2, 0, 0] };

  const pos = [0, 2.0001, 0];
  push(pos, moved, [floor, wall], false);
  assert.deepEqual(
    pos.map((v) => +v.toFixed(2)),
    [-0.1, 2, 0],
  );

  const back = part("back", [-1.55, 10, 0], [1, 20, 4]);
  const stuck = [0, 2.0001, 0];
  push(stuck, moved, [floor, wall, back], false);
  assert.equal(stuck[0].toFixed(2), "-0.05");

  // 밑에서 올라온 블록은 옆이 아니라 위로 민다
  const lifted = [0, 2, 0];
  const lift = part("lift", [0, -0.3, 0], [4, 1, 4]);
  push(lifted, { part: lift, delta: [0, 0.2, 0] }, [lift], false);
  assert.deepEqual(
    lifted.map((v) => +v.toFixed(3)),
    [0, 2.2, 0],
  );
});

/** 위아래로 움직이는 넓은 블록 곁에서 걸으며 뛴다. 한 프레임에 옆으로 가장 많이 움직인 거리와 마지막 자리를 돌려준다 */
function jumpNear(blockY, speed, jumpAt, power, lockZ) {
  const wide = (y) => part("a", [0, y, 0], [40, 1, 40]);
  const floor = part("floor", [0, -0.5, 0], [100, 1, 100]);
  const { view, motion } = start(wide(blockY), floor);
  const pos = [0, 2.0001, 0];
  const vel = [4, 0, 0];
  let grounded = true;
  let farthest = 0;
  for (let i = 0; i < 90; i++) {
    const now = (i * 1000) / 60;
    if (i % 3 === 0) motion.update(wide(blockY + (speed * (i + 3)) / 60), now);
    const before = pos[0];
    moveWithParts(pos, grounded, motion, view.parts, now, lockZ);
    if (i === jumpAt) vel[1] = power;
    vel[1] -= 1;
    const solids = [...view.parts.values()];
    grounded = moveAndCollide(pos, vel, 1 / 60, solids, lockZ);
    farthest = Math.max(farthest, Math.abs(pos[0] - before));
  }
  return {
    farthest,
    feet: pos[1] - 2 - (view.parts.get("a").position[1] + 0.5),
  };
}

test("걸으며 뛰는 중에 올라온 발판에 닿아도 발판 끝으로 튀지 않고 발판 위에 선다", () => {
  for (const is2d of [false, true])
    for (const speed of [2, 4, 8])
      for (const power of [8, 22])
        for (let jumpAt = 5; jumpAt < 20; jumpAt++) {
          const { farthest, feet } = jumpNear(-0.5, speed, jumpAt, power, is2d);
          const label = `${is2d ? "2D" : "3D"}, 발판 속도 ${speed}, 힘 ${power}, ${jumpAt}번째`;
          assert.ok(farthest < 0.1, `${label}: ${farthest}`);
          assert.ok(Math.abs(feet) < 0.01, `${label}: ${feet}`);
        }
});

/** 블록 하나가 정해진 대로 움직이는 동안 바닥에서 걷거나 뛴다. 프레임마다의 자리를 돌려준다 */
function walkUnder({ size, at, walk = 0, jumpAt = [], lockZ = false, still }) {
  const block = (sec) => part("a", at(sec), size);
  const floor = part("floor", [0, -0.5, 0], [100, 1, 100]);
  const { view, motion } = start(...[block(0), floor, still].filter(Boolean));
  const pos = [0, 2.0001, 0];
  const vel = [walk, 0, 0];
  let grounded = true;
  const path = [];
  for (let i = 0; i < 240; i++) {
    const now = (i * 1000) / 60;
    if (i % 3 === 0) motion.update(block((i + 3) / 60), now);
    moveWithParts(pos, grounded, motion, view.parts, now, lockZ);
    if (jumpAt.includes(i)) vel[1] = 22;
    vel[0] = walk;
    vel[1] -= 1;
    const solids = solidParts(motion, view.parts);
    grounded = moveAndCollide(pos, vel, 1 / 60, solids, lockZ);
    path.push([...pos]);
  }
  return { path, motion };
}
const farthestStep = (path) =>
  Math.max(...path.slice(1).map((p, i) => Math.abs(p[0] - path[i][0])));

test("내려온 천장에 눌리면 튀거나 올라가지 않고 통과하며, 천장이 떠나면 다시 부딪힌다", () => {
  // 6에서 0.5까지 내려왔다가 다시 6으로 올라간다
  const at = (sec) => [0, 0.5 + Math.abs(sec - 1.5) * 3.7, 0];
  for (const lockZ of [false, true])
    for (const walk of [0, 4]) {
      const size = [40, 1, 40];
      const { path, motion } = walkUnder({ size, at, walk, lockZ });
      const label = `${lockZ ? "2D" : "3D"}, 걷는 속도 ${walk}`;
      assert.ok(farthestStep(path) < 0.1, `${label}: ${farthestStep(path)}`);
      for (const [, y] of path)
        assert.ok(Math.abs(y - 2) < 0.01, `${label}: ${y}`);
      assert.equal(motion.pressing.size, 0, label);
    }
});

test("발판을 타고 올라가 고정된 천장에 눌려도 튀거나 천장 위로 올라가지 않는다", () => {
  const ceiling = part("ceiling", [0, 9, 0], [40, 1, 40]); // 아랫면 8.5
  const at = (sec) => [0, Math.min(7, -0.5 + sec * 3), 0];
  for (const lockZ of [false, true])
    for (const walk of [0, 4]) {
      const size = [40, 1, 40];
      const { path } = walkUnder({ size, at, walk, lockZ, still: ceiling });
      const label = `${lockZ ? "2D" : "3D"}, 걷는 속도 ${walk}`;
      assert.ok(farthestStep(path) < 0.1, `${label}: ${farthestStep(path)}`);
      const top = Math.max(...path.map(([, y]) => y));
      assert.ok(top > 6 && top < 6.51, `${label}: ${top}`); // 천장에 머리가 닿는 높이
      assert.equal(path.at(-1)[1].toFixed(2), "2.00", label); // 발판을 통과해 바닥으로 떨어진다
    }
});

/** 내려가는 발판(폭 20)의 서버 윗면으로 순간이동해 walk로 걷는다. 발판에서 본 마지막 자리와 한 번에 옆으로 간 최대 거리 */
function teleportOntoLift({ speed, walk, lockZ }) {
  const lift = (sec) => part("a", [0, 60 - speed * sec, 0], [20, 1, 20]);
  const { view, motion } = start(lift(0));
  const pos = [0, 100, 0];
  const vel = [0, 0, 0];
  let grounded = false;
  const path = [];
  for (let i = 0; i < 90; i++) {
    const now = (i * 1000) / 60;
    if (i % 3 === 0) motion.update(lift(i / 60), now);
    // 화면의 발판은 서버보다 늦어 이보다 위에 있다
    if (i === 60) pos[1] = lift(1).position[1] + 0.5 + 2;
    if (i >= 60) path.push([...pos]);
    moveWithParts(pos, grounded, motion, view.parts, now, lockZ);
    if (i < 60) continue;
    vel[0] = walk;
    vel[1] -= 1;
    const solids = solidParts(motion, view.parts);
    grounded = moveAndCollide(pos, vel, 1 / 60, solids, lockZ);
  }
  path.push([...pos]);
  return {
    height: pos[1] - view.parts.get("a").position[1],
    step: farthestStep(path),
  };
}

test("내려가는 발판 위로 순간이동하면 화면의 발판에 살짝 파묻혀도, 걷고 있어도 발판 위에 선다", () => {
  for (const speed of [1, 3, 6])
    for (const walk of [0, 4, -16])
      for (const lockZ of [false, true]) {
        const { height, step } = teleportOntoLift({ speed, walk, lockZ });
        const label = `속도 ${speed}, 걷기 ${walk}, ${lockZ ? "2D" : "3D"}`;
        assert.ok(Math.abs(height - 2.5) < 0.1, `${label}: ${height}`);
        assert.ok(step < 0.3, `${label}: ${step}`);
      }
});

test("순간이동한 자리의 머리 위가 막혀 있으면 막은 블록 속으로 올리지 않는다", () => {
  const lift = part("a", [0, 5, 0], [20, 1, 20]); // 윗면 5.5. 위에 서려면 높이 4가 필요하다
  const ceiling = part("b", [0, 9.4, 0], [20, 1, 20]); // 아랫면 8.9
  const { view, motion } = start(lift, ceiling);
  const pos = [0, 7.1, 0];
  moveWithParts(pos, false, motion, view.parts, 0, false);
  assert.deepEqual(pos, [0, 7.1, 0]);
});

test("조금씩 올라가며 옆에서 미는 블록과 벽 사이에서 뛰어도 튀지 않는다", () => {
  const wall = part("wall", [-4, 4, 0], [5, 3, 40]); // 오른쪽 면이 -1.5
  const at = (sec) => [Math.max(4, 8 - sec * 3), 4 + sec * 0.3, 0];
  const jumpAt = [100, 140, 180];
  for (const walk of [0, 4, -4]) {
    const size = [8, 3, 40];
    const { path } = walkUnder({ size, at, walk, jumpAt, still: wall });
    assert.ok(farthestStep(path) < 0.3, `${walk}: ${farthestStep(path)}`);
    for (const [, y] of path) assert.ok(y > 1.99, `${walk}: ${y}`);
  }
});

test("벽과 벽 사이에 끼어도 벽 꼭대기로 올라가거나 뒤의 벽을 뚫지 않는다", () => {
  const back = part("back", [-2, 10, 0], [1, 20, 40]); // 오른쪽 면이 -1.5
  const at = (sec) => [Math.max(-0.5, 5 - sec * 3), 10, 0];
  for (const walk of [0, 4, -4]) {
    const { path, motion } = walkUnder({
      size: [1, 20, 40],
      at,
      walk,
      still: back,
    });
    assert.ok(
      path.every(([, y]) => y < 2.01),
      `걷는 속도 ${walk}`,
    );
    assert.ok(
      path.every(([x]) => x > -0.51),
      `걷는 속도 ${walk}`,
    );
    // 벽 쪽으로 걸으면 빠져나가고, 아니면 낀 채로 있다
    assert.equal(motion.pressing.size, walk > 0 ? 0 : 1, `걷는 속도 ${walk}`);
  }
});

test("걸으며 뛰는 중에 내려온 천장에 머리가 닿아도 옆으로 튀지 않는다", () => {
  for (const is2d of [false, true])
    for (let jumpAt = 5; jumpAt < 20; jumpAt++) {
      // 90프레임 동안 9에서 6까지 내려온다. 바닥에 선 머리(4)에는 닿지 않는다
      const { farthest } = jumpNear(9, -2, jumpAt, 26, is2d);
      assert.ok(
        farthest < 0.1,
        `${is2d ? "2D" : "3D"}, ${jumpAt}번째: ${farthest}`,
      );
    }
});

/** 발판에 탄 채로 화면을 그리는 순서(블록 옮기기, 내 캐릭터 계산)를 되풀이하고 마지막 자리를 돌려준다 */
function rideAgainst(wallSpeed, axis = 0, sign = 1) {
  const along = (v, y = 0) => {
    const p = [0, y, 0];
    p[axis] = v * sign;
    return p;
  };
  const wallSize = axis === 0 ? [1, 20, 9] : [9, 20, 1];
  const { view, motion } = start(
    part("a", [0, -0.5, 0], [40, 1, 40]),
    part("wall", along(4, 10), wallSize),
  );
  const pos = [0, 2.0001, 0];
  let next = 0;
  for (let now = 0; now < 1500; now += 16) {
    for (; next * 50 <= now; next++) {
      const sec = (next + 1) * 0.05;
      motion.update(part("a", along(5 * sec, -0.5), [40, 1, 40]), now);
      const wall = along(4 + wallSpeed * sec, 10);
      motion.update(part("wall", wall, wallSize), now);
    }
    moveWithParts(pos, true, motion, view.parts, now, false);
    moveAndCollide(pos, [0, -1, 0], 0.016, [...view.parts.values()], false);
  }
  const gap = view.parts.get("wall").position[axis] - pos[axis];
  return { y: pos[1], gap: gap * sign };
}

test("발판을 탄 채 벽에 닿으면 벽 위로 올라가지 않고 벽 앞에서 밀려난다", () => {
  // 마주 오는 벽(빠르게, 느리게), 가만히 있는 벽, 같은 쪽으로 느리게 가는 벽
  for (const speed of [-5, -1, 0, 2])
    for (const axis of [0, 2])
      for (const sign of [1, -1]) {
        const { y, gap } = rideAgainst(speed, axis, sign);
        const label = `벽 속도 ${speed}, 축 ${axis}, 방향 ${sign}`;
        assert.equal(y.toFixed(2), "2.00", label);
        assert.equal(gap.toFixed(2), "1.50", label);
      }
});
