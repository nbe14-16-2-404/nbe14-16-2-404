// 게임 에디터(public/studio)가 쓰는 three.js 와 Monaco 를 node_modules 에서 public/studio/lib 으로 복사한다.
//
// 에디터는 로그인 쿠키와 비밀키를 다루는 페이지라 CDN 에서 스크립트를 받지 않는다. Monaco 는 파일을 스스로 더 불러오고
// 웹 워커도 띄우는데, 거기에는 SRI(integrity)를 붙일 수 없다. 그래서 pnpm-lock.yaml 로 고정된 파일을 같은 주소에서 준다.
//
// pnpm dev / pnpm build 앞에서 저절로 실행된다. 결과 폴더는 커밋하지 않는다.
import { cp, mkdir, rm } from "node:fs/promises";
import { fileURLToPath } from "node:url";

const front = new URL("../", import.meta.url);
const lib = new URL("public/studio/lib/", front);

/** [node_modules 안의 경로, lib 안의 경로] */
const FILES = [
  ["three/build/three.module.js", "three/three.module.js"],
  [
    "three/examples/jsm/controls/OrbitControls.js",
    "three/addons/controls/OrbitControls.js",
  ],
  [
    "three/examples/jsm/controls/TransformControls.js",
    "three/addons/controls/TransformControls.js",
  ],
  ["monaco-editor/min/vs", "monaco/vs"],
];

await rm(lib, { recursive: true, force: true });
await mkdir(lib, { recursive: true });
for (const [from, to] of FILES)
  await cp(
    fileURLToPath(new URL(`node_modules/${from}`, front)),
    fileURLToPath(new URL(to, lib)),
    { recursive: true, dereference: true },
  );
