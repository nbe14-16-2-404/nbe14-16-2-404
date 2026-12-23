// 예전 버전을 불러올 때 스크립트 파일이 모두 바뀌는지. 섞이면 다음 저장 때 초안을 덮어쓴다. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

// 화면이 없으므로 script-files.js 가 쓰는 만큼만 흉내 낸다. 코드 편집기(Monaco)는 띄우지 않아 기본 입력칸을 쓴다
const elements = {};
const newElement = () => ({
  value: "",
  children: [],
  listeners: {},
  replaceChildren(...children) {
    this.children = children;
  },
  addEventListener(type, listener) {
    this.listeners[type] = listener;
  },
  focus() {},
  setSelectionRange() {},
});
const $ = (id) => (elements[id] ??= newElement());
globalThis.document = { getElementById: $, createElement: newElement };
globalThis.Option = class {
  constructor(text, value) {
    Object.assign(this, { text, value });
  }
};

const { getScripts, openScripts, replaceScripts } =
  await import("../../public/studio/script-files.js");

const fileNames = () => $("script-file").children.map((option) => option.text);
const type = (code) => {
  $("script").value = code;
  $("script").listeners.input();
};

test("불러온 버전의 스크립트와 모듈만 남고, 그 뒤 고친 것도 그 버전에 들어간다", () => {
  openScripts(
    {
      script: "// v2",
      modules: [
        { name: "shop", code: "// v2 shop" },
        { name: "onlyV2", code: "" },
      ],
    },
    () => {},
  );
  // 모듈을 열어 고치던 중에 불러온다
  $("script-file").onchange({
    target: { value: $("script-file").children[1].value },
  });
  type("// v2 shop 고치는 중");
  assert.equal(getScripts().modules[0].code, "// v2 shop 고치는 중");

  const v1 = {
    script: "// v1",
    modules: [
      { name: "map", code: "// v1 map" },
      { name: "shop", code: "// v1 shop" },
    ],
  };
  const oldIds = $("script-file").children.map((option) => option.value);
  replaceScripts(v1);

  assert.deepEqual(getScripts(), v1);
  assert.deepEqual(fileNames(), ["server.js", "map.js", "shop.js"]);
  assert.equal($("script").value, "// v1"); // server.js 가 열린다
  // 파일 id 가 같으면 코드 편집기가 옛 내용과 되돌리기 기록을 이어 쓴다
  for (const { value } of $("script-file").children)
    assert.ok(!oldIds.includes(value), value);

  type("// v1 고침");
  assert.deepEqual(getScripts(), { ...v1, script: "// v1 고침" });
});

test("모듈이 생기기 전에 발행한 버전을 불러오면 모듈이 남지 않는다", () => {
  replaceScripts({ script: "// 옛날" });
  assert.deepEqual(getScripts(), { script: "// 옛날", modules: [] });
  assert.deepEqual(fileNames(), ["server.js"]);
});
