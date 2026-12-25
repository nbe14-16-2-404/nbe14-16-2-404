// 블록에 붙이는 글자 그림의 크기. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { textCanvasSize, textSize } from "../../public/studio/engine.js";

test("길쭉하거나 납작한 블록도 글자 그림의 비율이 블록 면과 같고, 한 장의 크기는 정해진 만큼을 넘지 않는다", () => {
  for (const [w, h] of [
    [4, 4],
    [1.5, 12],
    [1, 40],
    [12, 0.5],
    [30, 1],
  ]) {
    const [width, height] = textCanvasSize(w, h);
    const stretch = height / width / (h / w);
    assert.ok(Math.abs(stretch - 1) < 0.03, `${w}x${h}: ${width}x${height}`);
    assert.ok(width * height <= 512 * 1024 * 1.01 && height >= 48);
  }
  // 맵에서 가장 길쭉한 블록도 그릴 수 있는 크기다
  for (const [width, height] of [
    textCanvasSize(0.1, 2000),
    textCanvasSize(2000, 0.1),
  ])
    assert.ok(Math.min(width, height) >= 1 && Math.max(width, height) <= 2048);
});

test("비율이 평범한 블록은 폭을 512로 그린다", () => {
  assert.deepEqual(textCanvasSize(4, 4), [512, 512]);
  assert.deepEqual(textCanvasSize(4, 8), [512, 1024]);
  assert.deepEqual(textCanvasSize(10, 1), [512, 51]);
});

test("아주 좁은 블록에서도 글자가 폭을 넘지 않으면서 폭을 채운다", () => {
  const [W, H] = textCanvasSize(1, 40);
  const widest = 1000; // 100px 로 쓴 한글 열 글자
  const drawn = (widest * textSize(W, H, 1, widest)) / 100;
  assert.ok(drawn <= W && drawn > W * 0.9, `${W} 중 ${drawn}`);
});

test("아주 긴 줄은 폭의 1/50까지만 줄이고, 줄이 많으면 높이에 맞춘다", () => {
  assert.equal(textSize(500, 500, 1, 100_000), 10);
  assert.ok(textSize(500, 500, 100, 100) * 100 <= 500);
});
