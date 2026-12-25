// 블록 복사·붙여넣기에서 클립보드에 담긴 값을 다루는 부분. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  copyInRow,
  hasOverlap,
  isRowHidden,
  placeParts,
  readParts,
} from "../../public/studio/clipboard.js";

const wall = {
  name: "벽",
  kind: "Spawn",
  shape: "Ball",
  position: [1.5, 2, -3],
  size: [4, 1, 4],
  color: "#12abEF",
  transparency: 0.5,
  layer: -3,
  canCollide: false,
  text: "안녕\n하세요",
};
const read = (...parts) => readParts(JSON.stringify(parts));
const at = (...position) => ({ position, size: [4, 1, 4] });
const positions = (parts) => parts.map((p) => p.position);

test("복사한 블록의 값은 그대로 두고, id 와 잠금, 모르는 값은 버린다", () => {
  const copied = { ...wall, id: "p1", locked: true, onclick: "alert(1)" };
  assert.deepEqual(read(copied), [wall]);
});

test("우리가 복사한 블록이 아니면 null 이다", () => {
  for (const json of ["", "안녕", "null", "{}", "[]", "[null]", "[1]"])
    assert.equal(readParts(json), null, json);
  assert.equal(read(wall, { ...wall, position: [0, "1", 0] }), null);
  assert.equal(read({ ...wall, size: [1, 2] }), null);
  assert.equal(readParts(" ".repeat(3_000_000) + JSON.stringify([wall])), null);
});

test("이상한 값은 서버와 같은 기본값과 범위로 맞춘다", () => {
  const [part] = read({
    name: { a: 1 },
    kind: "<b>",
    shape: "constructor",
    position: [1e300, -1e300, 0],
    size: [-1, 0, 1e300],
    color: ["#123456"], // 정규식은 배열도 글자로 바꿔 통과시킨다
    transparency: "1",
    layer: 99,
    text: ["<img>"],
  });
  assert.deepEqual(part, {
    name: "Part",
    kind: "Part",
    shape: "Block",
    position: [5000, -5000, 0],
    size: [0.1, 0.1, 2000],
    color: "#a3a3a3",
    transparency: 0,
    layer: 10,
    canCollide: true,
    text: "",
  });
  assert.equal(read({ ...wall, color: "red" })[0].color, "#a3a3a3");
  const [long] = read({
    ...wall,
    name: "가".repeat(99),
    text: "나".repeat(99),
  });
  assert.deepEqual([long.name.length, long.text.length], [50, 80]);
});

test("자리가 비어 있으면 복사한 자리에 그대로 놓는다", () => {
  const parts = [at(0.125, 0, 0), at(10, 1, -3)];
  placeParts(parts, [at(50, 0, 0)], "3d");
  assert.deepEqual(positions(parts), [
    [0.125, 0, 0],
    [10, 1, -3],
  ]);
});

test("여러 번 붙여 넣으면 간격을 지키며 옆으로 줄지어 놓인다", () => {
  const source = [at(0.1, 0, 0), at(10.1, 1, -3)];
  const map = [...source];
  for (const x of [15.1, 30.1]) {
    const parts = structuredClone(source);
    placeParts(parts, map, "3d");
    assert.deepEqual(positions(parts), [
      [x, 0, 0],
      [x + 10, 1, -3],
    ]);
    map.push(...parts);
  }
});

test("2D 맵에는 z=0 으로 놓고, 그 자리가 비었는지 본다", () => {
  const parts = [at(0, 0, 7)];
  placeParts(parts, [at(0, 0, 0)], "2d");
  assert.deepEqual(positions(parts), [[5, 0, 0]]);
});

test("옆으로 옮기다 맵의 범위를 넘으면 놓을 수 없다고 알린다", () => {
  const floor = { position: [4000, 0, 0], size: [900, 1, 10] };
  const paste = (map) => placeParts([structuredClone(floor)], map, "3d");
  assert.equal(paste([]), true);
  assert.equal(paste([floor]), true); // 4901
  assert.equal(paste([floor, at(4901, 0, 0)]), false);
});

test("z만 다르던 블록은 2D 맵에서 겹친다고 알린다", () => {
  const pillars = [at(0, 0, 0), at(0, 0, 8)];
  assert.equal(hasOverlap(pillars), false);
  placeParts(pillars, [], "2d");
  assert.equal(hasOverlap(pillars), true);
});

test("줄지어 복제하면 거리만큼씩 떨어지고, 원래 블록은 그대로이고, 잠금은 풀린다", () => {
  const step = { ...at(0, 0.125, 0), locked: true };
  const copies = copyInRow([step, at(0, 5, 0)], 3, [0.1, 0, -4]);

  assert.deepEqual(positions(copies), [
    [0.1, 0.125, -4],
    [0.1, 5, -4],
    [0.2, 0.125, -8],
    [0.2, 5, -8],
    [0.3, 0.125, -12], // 소수 오차 없이, 옮기지 않는 축은 반올림하지 않는다
    [0.3, 5, -12],
  ]);
  assert.ok(copies.every((copy) => copy.locked === false));
  copies[0].size[0] = 99;
  assert.deepEqual(step, { ...at(0, 0.125, 0), locked: true });
});

test("줄지어 복제한 블록이 하나라도 맵의 범위를 넘으면 만들지 않는다", () => {
  assert.equal(copyInRow([at(0, 0, 0)], 5, [0, -1000, 0]).length, 5);
  assert.equal(copyInRow([at(0, 0, 0)], 6, [0, -1000, 0]), null);
});

test("줄지어 복제한 블록이 다른 블록과 자리도 크기도 똑같으면 알린다", () => {
  const isHidden = (parts, count, distance, others = []) =>
    isRowHidden(copyInRow(parts, count, distance), parts.length, [
      ...parts,
      ...others,
    ]);
  const pair = [at(0, 0, 0), at(4, 0, 0)];

  assert.equal(isHidden(pair, 3, [4, 0, 0]), true); // 묶음의 간격과 거리가 같다
  assert.equal(isHidden(pair, 3, [8, 0, 0]), false);
  assert.equal(isHidden([pair[0]], 3, [0, 0, 0]), true);
  assert.equal(isHidden([pair[0]], 3, [0.001, 0, 0]), true); // 반올림되어 겹친다
  assert.equal(isHidden([pair[0]], 3, [2, 0, 0], [pair[1]]), true); // 고르지 않은 블록
  const small = { ...pair[1], size: [1, 1, 1] };
  assert.equal(isHidden([pair[0]], 3, [2, 0, 0], [small]), false); // 크기가 달라 보인다
  assert.equal(isHidden([pair[0], { ...pair[0] }], 2, [4, 0, 0]), false); // 처음부터 겹쳐 있었다
});
