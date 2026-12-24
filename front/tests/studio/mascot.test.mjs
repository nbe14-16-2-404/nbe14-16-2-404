// 상자 캐릭터를 세종 마스코트로 바꾸는 부분(mascot.js). 실행: pnpm test
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { test } from "node:test";

// 이름표는 캔버스에 그린다. 그림은 보지 않으므로 무엇을 불러도 되는 가짜면 된다
const context = new Proxy({}, { get: () => () => {}, set: () => true });
globalThis.document = {
  createElement: () => ({ getContext: () => context }),
};

// 브라우저 대신 public 폴더의 파일을 돌려준다. Node 의 Request 는 "/studio/..." 같은 주소를 받지 않는다
let online = true;
globalThis.ProgressEvent ??= class extends Event {};
globalThis.Request = class {
  constructor(url) {
    this.url = url;
  }
};
globalThis.fetch = async ({ url }) => {
  if (!online) throw new Error("offline");
  return new Response(
    await readFile(new URL(`../../public${url}`, import.meta.url)),
  );
};

const THREE = await import("three");
const { createAvatar, disposeAvatar, setAvatarColor, setAvatarTransparency } =
  await import("../../public/studio/avatar.js");
const { animateMascot, attachMascot, releaseMascot } =
  await import("../../public/studio/mascot.js");

/** 장면에 들어와 있는 캐릭터 */
const enter = (color = "#112233") => {
  const avatar = createAvatar("하준", color);
  new THREE.Scene().add(avatar);
  return avatar;
};
const colorOf = (avatar) =>
  `#${avatar.userData.body.material.color.getHexString()}`;

test("모델을 받지 못하면 상자 캐릭터로 남고, 다음에는 다시 받는다", async (t) => {
  t.mock.method(console, "warn", () => {});
  t.mock.method(console, "error", () => {});
  const avatar = enter();
  online = false;
  await attachMascot(avatar);
  online = true;

  assert.equal(avatar.userData.figure.children.length, 3);
  animateMascot(avatar, 5, true, 0.1); // 상자여도 오류가 나지 않는다

  await attachMascot(avatar);
  assert.ok(avatar.userData.motion);
});

test("플레이어의 색이 곤룡포의 색이 되고, 다른 사람에게 번지지 않는다", async () => {
  const [mine, other] = [enter("#112233"), enter("#445566")];
  await Promise.all([attachMascot(mine), attachMascot(other)]);
  assert.equal(colorOf(mine), "#112233");

  setAvatarColor(mine, "#ff0000");

  assert.equal(colorOf(mine), "#ff0000");
  assert.equal(colorOf(other), "#445566");
});

test("받기 전에 투명해진 캐릭터는 마스코트도 투명하다", async () => {
  const avatar = enter();
  setAvatarTransparency(avatar, 0.6);
  await attachMascot(avatar);
  assert.equal(avatar.userData.body.material.opacity, 0.4);
});

test("받는 사이에 나간 플레이어에게는 붙이지 않는다", async () => {
  const avatar = enter();
  const attaching = attachMascot(avatar);
  avatar.removeFromParent();
  await attaching;
  assert.equal(avatar.userData.motion, undefined);
});

test("움직임에 맞는 동작을 고른다", async () => {
  const avatar = enter();
  await attachMascot(avatar);
  const after = (speed, grounded) => {
    animateMascot(avatar, speed, grounded, 0.1);
    return avatar.userData.motion.current;
  };
  assert.equal(after(0, true), "Idle");
  assert.equal(after(16, true), "Walk");
  assert.equal(after(16, false), "Jump");
  assert.equal(after(0, true), "Idle");
});

test("한 명이 나가도 함께 쓰는 모양은 남기고, 화면을 닫을 때 지운다", async () => {
  const [leaving, staying] = [enter(), enter()];
  await Promise.all([attachMascot(leaving), attachMascot(staying)]);
  const { geometry, skeleton } = leaving.userData.body;
  assert.equal(geometry, staying.userData.body.geometry);
  let disposed = 0;
  geometry.addEventListener("dispose", () => disposed++);
  skeleton.computeBoneTexture(); // 화면에 그릴 때 three.js 가 만드는 것

  disposeAvatar(leaving);
  assert.equal(disposed, 0);
  assert.equal(skeleton.boneTexture, null);

  releaseMascot();
  assert.equal(disposed, 1);
});
