// 블록을 여러 개 골랐을 때의 계산. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  centerOf,
  copyDistance,
  hasBlock,
  hasLocked,
  moveAll,
  setField,
  sharedValue,
} from "../../public/studio/multi-edit.js";

const part = (position, size = [4, 1, 4]) => ({ position, size });

test("손잡이는 고른 블록들의 한가운데에 둔다", () => {
  assert.deepEqual(
    centerOf([part([0, 0.5, 0]), part([10, 4.5, -6])]),
    [5, 2.5, -3],
  );
  // 큰 블록과 작은 블록: 중심의 평균이 아니라 차지하는 범위의 가운데
  assert.deepEqual(
    centerOf([part([0, 0, 0], [20, 1, 1]), part([12, 0, 0], [4, 1, 1])]),
    [2, 0, 0],
  );
});

test("함께 옮겨도 블록끼리의 간격은 그대로다", () => {
  const parts = [part([0.1, 0, 0]), part([5.25, 1, -3])];
  for (let i = 0; i < 100; i++) moveAll(parts, [0.5, 0, -0.5]);
  assert.deepEqual(
    parts.map((p) => p.position),
    [
      [50.1, 0, -50],
      [55.25, 1, -53],
    ],
  );
});

test("복제한 블록들은 원래 블록들 옆으로 한 칸 떨어진다", () => {
  assert.equal(copyDistance([part([3, 0, 0])]), 5); // 하나면 자기 너비 + 1
  assert.equal(copyDistance([part([0, 0, 0]), part([10, 0, 0])]), 15);
});

test("하나라도 잠겼으면 잠긴 것으로 본다. 값이 없으면 잠기지 않은 것이다", () => {
  assert.equal(hasLocked([{}, { locked: false }]), false);
  assert.equal(hasLocked([{}, { locked: true }]), true);
});

test("값이 모두 같을 때만 그 값을 준다", () => {
  const read = (p) => p.canCollide;
  const [on, off] = [{ canCollide: true }, { canCollide: false }];
  assert.equal(sharedValue([off, off], read), false);
  assert.equal(sharedValue([on, off], read), null);
});

test("고친 칸만 모든 블록에 들어가고 나머지 값은 그대로다", () => {
  const parts = [
    { name: "벽", color: "#111111", transparency: 0.5 },
    { name: "문", color: "#222222", transparency: 0 },
  ];

  setField(parts, "color", "#ffffff", structuredClone(parts));

  assert.deepEqual(parts, [
    { name: "벽", color: "#ffffff", transparency: 0.5 },
    { name: "문", color: "#ffffff", transparency: 0 },
  ]);
});

test("값이 서로 다른 칸에 쳤다가 다시 비우면 원래 값으로 돌아간다", () => {
  const parts = [
    { name: "벽", text: "안녕", transparency: 0.5 },
    { name: "문", text: "", transparency: 0 },
  ];
  const shown = structuredClone(parts);

  for (const [field, typed] of [
    ["name", "a"],
    ["text", "a"],
    ["transparency", "1"],
  ]) {
    setField(parts, field, typed, shown);
    assert.equal(
      sharedValue(parts, (p) => String(p[field])),
      typed,
    );
    setField(parts, field, "", shown);
  }

  assert.deepEqual(parts, shown);
});

test("그리는 순서는 -10~10 정수로 맞추고, 비우면 0이다", () => {
  const parts = [{ layer: 1 }, { layer: 1 }];
  const shown = structuredClone(parts);
  const typed = (value) => {
    setField(parts, "layer", value, shown);
    return parts.map((p) => p.layer);
  };
  assert.deepEqual(typed("-99"), [-10, -10]);
  assert.deepEqual(typed("2.6"), [3, 3]);
  assert.deepEqual(typed(""), [0, 0]);
});

test("값이 같던 칸을 비우면 빈 값으로 바뀐다", () => {
  const parts = [
    { name: "벽", text: "안녕" },
    { name: "벽", text: "안녕" },
  ];
  const shown = structuredClone(parts);

  setField(parts, "text", "", shown);
  setField(parts, "name", "", shown);

  assert.deepEqual(parts, [
    { name: "Part", text: "" },
    { name: "Part", text: "" },
  ]);
});

test("크기 칸은 그 축만 모든 블록에 넣고, 비우면 블록마다 원래 크기로 돌아간다", () => {
  const parts = [part([0, 0, 0], [4, 1, 4]), part([10, 0, 0], [2, 1, 6])];
  const shown = structuredClone(parts);

  for (const typed of ["1", "12"]) setField(parts, "sx", typed, shown);
  assert.deepEqual(parts, [
    part([0, 0, 0], [12, 1, 4]),
    part([10, 0, 0], [12, 1, 6]),
  ]);

  setField(parts, "sy", "5", shown); // 값이 같던 칸
  for (const field of ["sx", "sy"]) setField(parts, field, "", shown);
  assert.deepEqual(parts, shown);
});

test("하나만 골랐을 때 크기 칸을 비우면 마지막에 넣은 크기가 남는다", () => {
  const parts = [part([0, 0, 0])];
  const shown = structuredClone(parts);

  for (const typed of ["2", ""]) setField(parts, "sx", typed, shown);

  assert.deepEqual(parts[0].size, [2, 1, 4]);
});

test("글자 칸은 고른 블록 중에 상자가 하나라도 있을 때만 쓸 수 있다", () => {
  assert.equal(hasBlock([{ shape: "Ball" }, { shape: "Cylinder" }]), false);
  assert.equal(hasBlock([{ shape: "Ball" }, { shape: "Block" }]), true);
  assert.equal(hasBlock([{ shape: "Ball" }, {}]), true); // shape 가 없는 예전 블록
});

test("함께 옮기다가 하나라도 맵의 범위에 닿으면 모두 멈춰 간격을 지킨다", () => {
  const parts = [part([4990, 0, 0]), part([4980, 0, 0])];

  assert.deepEqual(moveAll(parts, [50, -5, 0]), [10, -5, 0]);
  assert.deepEqual(
    parts.map((p) => p.position),
    [
      [5000, -5, 0],
      [4990, -5, 0],
    ],
  );
  assert.deepEqual(moveAll(parts, [50, 0, 0]), [0, 0, 0]);
});

test("이미 맵의 범위 밖에 있는 블록은 더 나가지 않고 안쪽으로만 움직인다", () => {
  const parts = [part([5003, 0, 0])];

  assert.deepEqual(moveAll(parts, [0, 0.5, 0]), [0, 0.5, 0]); // 옮기지 않은 축은 그대로다
  assert.deepEqual(moveAll(parts, [1, 0, 0]), [0, 0, 0]);
  assert.deepEqual(moveAll(parts, [-1, 0, 0]), [-1, 0, 0]);
  assert.deepEqual(parts[0].position, [5002, 0.5, 0]);
});

test("속성 칸에 넣은 자리와 크기는 서버와 같은 범위로 맞춘다", () => {
  const p = part([0, 0, 0]);
  for (const [field, value] of [
    ["px", "-9999"],
    ["py", "9999"],
    ["sx", "3000"],
    ["sy", "0"],
  ])
    setField([p], field, value, [p]);

  assert.deepEqual(p.position, [-5000, 5000, 0]);
  assert.deepEqual(p.size, [2000, 0.1, 4]);
});
