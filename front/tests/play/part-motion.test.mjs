// 움직이는 블록을 부드럽게 옮기고 캐릭터를 싣고 가는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  PartMotion,
  carry,
  partUnder,
  push,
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

  // 밑에서 올라온 블록은 옆으로 밀지 않는다. 충돌 계산이 위로 올려 준다
  const lifted = [0, 2, 0];
  const lift = part("lift", [0, -0.3, 0], [4, 1, 4]);
  push(lifted, { part: lift, delta: [0, 0.2, 0] }, [lift], false);
  assert.deepEqual(lifted, [0, 2, 0]);
});
