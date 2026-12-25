// 캐릭터의 색을 바꾸는 부분(avatar.js). 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

// 이름표는 캔버스에 그린다. 그림은 보지 않으므로 무엇을 불러도 되는 가짜면 된다
const context = new Proxy({}, { get: () => () => {}, set: () => true });
globalThis.document = {
  createElement: () => ({ getContext: () => context }),
};

const { createAvatar, setAvatarColor } =
  await import("../../public/studio/avatar.js");

const colorsOf = (avatar) => {
  const meshes = [];
  avatar.traverse((o) => o.isMesh && meshes.push(o));
  return meshes.map((o) => `#${o.material.color.getHexString()}`);
};

test("캐릭터의 색을 바꾸면 그 캐릭터의 몸통만 바뀐다", () => {
  const [mine, other] = [
    createAvatar("하준", "#112233"),
    createAvatar("서연", "#112233"),
  ];
  const [, head, face] = colorsOf(mine);

  setAvatarColor(mine, "#ff0000");

  assert.deepEqual(colorsOf(mine), ["#ff0000", head, face]);
  assert.deepEqual(colorsOf(other), ["#112233", head, face]);
});
