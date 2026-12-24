// 캐릭터를 투명하게 하는 부분(avatar.js). 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

// 이름표와 말풍선은 캔버스에 그린다. 그림은 보지 않으므로 무엇을 불러도 되는 가짜면 된다
const context = new Proxy(
  {},
  { get: () => () => ({ width: 10 }), set: () => true },
);
globalThis.document = {
  createElement: () => ({ getContext: () => context }),
};

const { addBubble, createAvatar, setAvatarTransparency, shownTransparency } =
  await import("../../public/studio/avatar.js");

const materialsOf = (avatar) => {
  const materials = [];
  avatar.traverse((o) => o.material && materials.push(o.material));
  return materials;
};
/** 그리는 방식을 정하는 값. 몸통·머리·얼굴·이름표(·말풍선) 순서 */
const looks = (avatar) =>
  materialsOf(avatar).map((m) => [m.opacity, m.transparent, m.depthWrite]);
const versions = (avatar) => materialsOf(avatar).map((m) => m.version);

test("투명하게 하면 그 캐릭터의 모든 부분이 함께 투명해지고, 0이면 처음 모습으로 돌아온다", () => {
  const [mine, other] = [
    createAvatar("하준", "#112233"),
    createAvatar("서연", "#112233"),
  ];
  addBubble(mine, "안녕");
  const before = looks(mine);

  setAvatarTransparency(mine, 0.75);
  assert.deepEqual(
    looks(mine).map(([opacity, transparent]) => [opacity, transparent]),
    Array(5).fill([0.25, true]),
  );
  assert.deepEqual(looks(other), before.slice(0, 4));

  setAvatarTransparency(mine, 1);
  assert.equal(mine.visible, false);
  assert.equal(other.visible, true);

  setAvatarTransparency(mine, 0);
  assert.equal(mine.visible, true);
  assert.deepEqual(looks(mine), before);
});

test("투명한 캐릭터가 새로 말하면 말풍선도 그만큼 투명하다", () => {
  const avatar = createAvatar("하준", "#112233");
  setAvatarTransparency(avatar, 0.75);
  assert.equal(addBubble(avatar, "안녕").material.opacity, 0.25);
});

test("자기 캐릭터만 다 사라지지 않고 흐리게 남는다", () => {
  assert.equal(shownTransparency(1, true), 0.7);
  assert.equal(shownTransparency(0.5, true), 0.5);
  assert.equal(shownTransparency(1, false), 1);
});

test("셰이더는 불투명과 투명 사이를 오갈 때만 다시 고른다", () => {
  const avatar = createAvatar("하준", "#112233");
  const [body] = versions(avatar);
  setAvatarTransparency(avatar, 0.1);
  setAvatarTransparency(avatar, 0.2);
  assert.equal(versions(avatar)[0], body + 1);
  setAvatarTransparency(avatar, 0);
  assert.equal(versions(avatar)[0], body + 2);
});
