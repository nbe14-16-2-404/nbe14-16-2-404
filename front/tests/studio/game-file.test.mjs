// 게임 파일 내보내기와 불러오기. 실행: pnpm test
import assert from "node:assert/strict";
import { test } from "node:test";

import {
  fileNameOf,
  hostWarning,
  readGame,
  writeGame,
} from "../../public/studio/game-file.js";

const part = (id, values) => ({
  id,
  name: "블록",
  kind: "Part",
  shape: "Ball",
  position: [1, 2, 0],
  size: [4, 1, 4],
  color: "#ff0000",
  transparency: 0.5,
  layer: 2,
  canCollide: false,
  text: "글자",
  locked: true,
  ...values,
});
const game = {
  title: "점프",
  description: "설명",
  allowedHosts: ["example.com"],
  place: {
    dimension: "2d",
    skyColor: "#7cc4ff",
    parts: [part("a"), part("b", { kind: "Spawn", shape: "Block" })],
    script: "const { hi } = require('shapes');",
    modules: [{ name: "shapes", code: "return { hi: 1 };" }],
  },
};
const readWith = (place) =>
  readGame(writeGame({ ...game, place: { ...game.place, ...place } }));

test("내보낸 파일을 불러오면 잠금과 id까지 같은 게임이 된다", () => {
  assert.deepEqual(readGame(writeGame(game)), { content: game });
});

test("게임 파일이 아니거나 내용이 잘못되면 이유를 알려 준다", () => {
  const withModule = (name, code) => ({ modules: [{ name, code }] });
  for (const [{ error, content }, expected] of [
    [readGame("글"), /게임 파일이 아닙니다/],
    [readGame("null"), /게임 파일이 아닙니다/],
    [readGame(JSON.stringify(game)), /게임 파일이 아닙니다/],
    [readGame('{"format":"studio-game","version":2}'), /버전/],
    [readGame('{"format":"studio-game","version":1}'), /맵이나 스크립트/],
    [readWith({ script: undefined }), /맵이나 스크립트/],
    [readWith({ parts: [part("a", { size: [1, 1] })] }), /잘못된 블록/],
    [readWith({ parts: [null] }), /잘못된 블록/],
    [readWith({ parts: Array(2001).fill(part("a")) }), /2000개/],
    [readWith({ modules: {} }), /모듈이 잘못된/],
    [readGame(writeGame({ ...game, allowedHosts: [1] })), /허용 도메인/],
    [readGame(writeGame({ ...game, allowedHosts: ["a.com\n안전"] })), /도메인/],
    [readWith(withModule("shop", undefined)), /코드가 없는 모듈/],
    [readWith(withModule("server", "")), /모듈 server/],
  ]) {
    assert.match(error ?? "", expected);
    assert.equal(content, undefined);
  }
});

test("id가 겹치거나 없는 블록은 새로 매겨 모두 남기고, 범위를 넘는 값은 맞춘다", () => {
  const { parts } = readWith({
    parts: [
      part("a"),
      part("a"),
      part(undefined, { position: [99999, 0, 7], color: "red" }),
    ],
  }).content.place;
  assert.equal(new Set(parts.map((p) => p.id)).size, 3);
  assert.ok(parts.every((p) => p.id));
  assert.deepEqual(parts[2].position, [5000, 0, 0]);
  assert.equal(parts[2].color, "#a3a3a3");
});

test("배경색이 색이 아니면 기본 배경색을 쓰도록 비운다", () => {
  for (const skyColor of [["#ffffff"], { toString: 1 }, "red", undefined])
    assert.equal(readWith({ skyColor }).content.place.skyColor, undefined);
});

test("요청을 보낼 곳이 있는 파일이면 비밀키를 보낼 수 있는 주소를 보여 준다", () => {
  assert.equal(hostWarning([]), "");
  assert.match(
    hostWarning(["a.com", "b.com"]),
    /비밀키[^]*- a\.com\n- b\.com\n$/,
  );
});

test("저장될 주소는 모두 안내에 나오고, 다 보여 줄 수 없는 파일은 읽지 않는다", () => {
  const readHosts = (allowedHosts) =>
    readGame(writeGame({ ...game, allowedHosts }));

  const { allowedHosts } = readHosts([
    ...Array(10).fill("a.com"),
    " HTTPS://A.com/path ",
    "hidden.com",
  ]).content;
  assert.deepEqual(allowedHosts, ["a.com", "hidden.com"]);
  assert.match(hostWarning(allowedHosts), /- a\.com\n- hidden\.com\n$/);

  const ofLength = (n) => "a".repeat(n - 4) + ".com";
  assert.ok(
    hostWarning(readHosts([ofLength(100)]).content.allowedHosts).includes(
      ofLength(100),
    ),
  );
  assert.match(readHosts([ofLength(101)]).error, /100자/);
  const many = Array.from({ length: 11 }, (_, i) => `a${i}.com`);
  assert.equal(readHosts(many.slice(1)).content.allowedHosts.length, 10);
  assert.match(readHosts(many).error, /10개/);
  for (const host of ["localhost", "a.com:80", "u@a.com", "", null])
    assert.match(readHosts([host]).error, /허용 도메인이 잘못된/);
});

test("파일 이름에 쓸 수 없는 글자를 바꾼다", () => {
  assert.equal(fileNameOf(' 점프/맵: "1" '), "점프_맵_ _1_.json");
  assert.equal(fileNameOf(" "), "game.json");
});
