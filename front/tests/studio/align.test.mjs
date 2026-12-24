// 블록 줄 맞추기와 간격 벌리기의 계산. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { align, spread } from "../../public/studio/align.js";
import { range } from "../../public/studio/multi-edit.js";

/** x 축의 자리와 크기만 다른 블록들 */
const row = (...blocks) =>
  blocks.map(([x, width], i) => ({
    id: `p${i}`,
    position: [x, 5, -3],
    size: [width, 1, 4],
  }));
const xs = (parts) => parts.map((p) => p.position[0]);

test("고른 블록을 감싸는 상자의 끝이나 가운데에, 블록 크기를 셈에 넣어 맞춘다", () => {
  const blocks = [
    [0, 4], // -2 ~ 2
    [10, 2], // 9 ~ 11
    [3, 1],
  ];
  for (const [side, expected] of [
    ["min", [0, -1, -1.5]],
    ["center", [4.5, 4.5, 4.5]],
    ["max", [9, 10, 10.5]],
  ]) {
    const parts = row(...blocks);
    assert.equal(align(parts, 0, side), true);
    assert.deepEqual(xs(parts), expected);
    assert.deepEqual(parts[0].position.slice(1), [5, -3]); // 다른 축은 그대로
    assert.equal(align(parts, 0, side), false); // 이미 맞춰져 있다
  }
});

test("크기가 달라도 빈 간격이 같게 벌리고 양 끝은 그대로 둔다", () => {
  // 고른 순서가 자리 순서와 달라도 된다
  const parts = row([20, 2], [3, 6], [0, 2], [4, 1]);
  assert.equal(spread(parts, 0), true);
  // 빈 곳 1 ~ 19 에서 블록 길이 7을 뺀 11을 셋으로 나눈다
  assert.deepEqual(xs(parts), [20, 7.67, 0, 14.83]);
  assert.equal(spread(parts, 0), false);
});

test("조금 겹치면 겹친 길이를 같게, 많이 겹치면 중심 사이를 같게 한다", () => {
  const some = row([0, 4], [1, 4], [6, 4]);
  spread(some, 0);
  assert.deepEqual(xs(some), [0, 3, 6]);

  // 빈 간격만 맞추면 큰 블록이 오른쪽 끝을 지나쳐 순서가 뒤바뀐다
  const many = row([0, 1], [2, 100], [3, 1], [9, 1]);
  spread(many, 0);
  assert.deepEqual(xs(many), [0, 3, 6, 9]);
  assert.equal(spread(many, 0), false);
});

test("같은 자리에 있거나 두 개뿐이면 벌리지 않는다", () => {
  assert.equal(spread(row([5, 1], [5, 10], [5, 4]), 0), false);
  assert.equal(spread(row([0, 1], [5, 1]), 0), false);
});

test("고른 순서와 상관없이 같은 결과가 되고, 범위를 넘지 않으며, 다시 해도 바뀌지 않는다", () => {
  let seed = 1;
  const random = () => (seed = (seed * 48271) % 2147483647) / 2147483647;
  const actions = {
    min: (parts) => align(parts, 0, "min"),
    center: (parts) => align(parts, 0, "center"),
    max: (parts) => align(parts, 0, "max"),
    spread: (parts) => spread(parts, 0),
  };
  for (let i = 0; i < 2000; i++) {
    // 겹치는 경우와 자리가 같은 경우도 나오게 좁은 곳에 놓는다. 셋 중 하나는 0.01 단위가 아니다
    const unit = [1, 0.01, 0.0037][i % 3];
    const blocks = Array.from({ length: 2 + (i % 6) }, () => [
      Math.round((random() * 40 - 20) / unit) * unit,
      Math.max(0.1, Math.ceil((random() * 9) / unit) * unit),
    ]);
    for (const [name, run] of Object.entries(actions)) {
      const parts = row(...blocks);
      const reversed = row(...blocks).reverse();
      const start = xs(parts);
      // 맞추기는 감싸는 상자를, 벌리기는 양 끝 블록의 중심을 넘지 않는다
      const extent = () =>
        name === "spread"
          ? { min: Math.min(...xs(parts)), max: Math.max(...xs(parts)) }
          : range(parts, 0);
      const before = extent();
      const label = `${name} ${JSON.stringify(blocks)}`;
      const isMoved = run(parts);
      run(reversed);
      assert.equal(isMoved, xs(parts).join() !== start.join(), label);
      assert.deepEqual(reversed.reverse(), parts, label);
      const after = extent();
      assert.ok(after.min > before.min - 0.0051, label); // 반올림한 만큼은 넘을 수 있다
      assert.ok(after.max < before.max + 0.0051, label);
      const once = xs(parts);
      assert.equal(run(parts), false, label);
      assert.deepEqual(xs(parts), once, label);
    }
  }
});

test("맵 끝의 큰 블록에 맞춰도 자리가 맵의 범위를 넘지 않는다", () => {
  const big = { id: "a", position: [5000, 0, 0], size: [2000, 1, 1] };
  const small = { id: "b", position: [4500, 0, 0], size: [4, 1, 1] };

  assert.equal(align([big, small], 0, "max"), true);
  assert.equal(small.position[0], 5000);
  assert.equal(align([big, small], 0, "max"), false);
});
