// 움직이는 발판에 탄 다른 플레이어를 보여 주는 규칙. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { PLAYER_HALF } from "../../public/studio/engine.js";
import {
  Follower,
  PartMotion,
  ridingOf,
} from "../../src/domain/play/partMotion.ts";

const STAND = 0.5 + PLAYER_HALF[1]; // 높이가 1인 발판의 중심에서 본, 그 위에 선 캐릭터의 높이
const RATIO = 0.2;

function start() {
  const lift = {
    id: "lift",
    position: [0, 0, 0],
    size: [8, 1, 8],
    color: "#ffffff",
  };
  const parts = new Map([["lift", lift]]);
  const motion = new PartMotion({
    parts,
    upsertPart: (p) => parts.set(p.id, p),
    movePart: (id, position) => (parts.get(id).position = position),
  });
  const moveTo = (x) => (parts.get("lift").position = [x, 0, 0]);
  return { parts, motion, lift, moveTo };
}

test("발판에 탄 사람은 위치가 늦게 와도 발판 위 제자리에 있다", () => {
  const { parts, moveTo } = start();
  const other = new Follower([1, STAND, 0]);
  for (let i = 0; i < 200; i++) {
    moveTo(i * 0.2);
    // 서버를 거친 위치는 발판보다 2만큼 뒤에 있다
    other.receive([i * 0.2 - 2, STAND, 0], { id: "lift", o: [1, STAND, 0] });
    other.advance(parts, RATIO);
    assert.ok(Math.abs(other.pos[0] - (i * 0.2 + 1)) < 1e-9);
  }
});

test("발판에 타거나 내릴 때 한 번에 튀지 않고 조금씩 옮겨 간다", () => {
  const { parts, moveTo } = start();
  const other = new Follower([0, STAND, 0]);
  let before = 0;
  for (let i = 0; i < 90; i++) {
    moveTo(i * 0.2);
    const on = i >= 30 && i < 60 ? { id: "lift", o: [0, STAND, 0] } : undefined;
    other.receive([i * 0.2 - 2, STAND, 0], on);
    other.advance(parts, RATIO);
    assert.ok(Math.abs(other.pos[0] - before) < 1, `${i}: ${before}`);
    before = other.pos[0];
  }
});

test("발판이 순간이동하면 따라가지 않고, 발판이 사라지면 서버가 보낸 자리로 간다", () => {
  const { parts, moveTo } = start();
  const other = new Follower([0, STAND, 0]);
  other.receive([0, STAND, 0], { id: "lift", o: [0, STAND, 0] });
  other.advance(parts, RATIO);
  moveTo(500);
  other.receive([0, STAND, 0], undefined);
  other.advance(parts, RATIO);
  assert.equal(other.pos[0], 0);

  other.receive([3, STAND, 0], { id: "lift", o: [0, STAND, 0] });
  parts.delete("lift");
  other.advance(parts, 1);
  assert.equal(other.pos[0], 3);
});

test("움직이는 발판 위에 서 있을 때만 발판을 알린다", () => {
  const { parts, motion, lift } = start();
  const pos = [1, STAND, 2];
  assert.equal(ridingOf(pos, true, motion, parts), undefined); // 멈춘 블록

  motion.update({ ...lift, position: [1, 0, 0] }, 0);
  assert.deepEqual(ridingOf(pos, true, motion, parts), {
    id: "lift",
    o: [1, STAND, 2],
  });
  assert.equal(ridingOf(pos, false, motion, parts), undefined); // 뛰는 중
  assert.equal(ridingOf([50, STAND, 0], true, motion, parts), undefined); // 다른 곳
});
