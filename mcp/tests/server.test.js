// 가짜 백엔드를 띄우고, Claude 처럼 MCP 로 도구를 부른다. 실행: pnpm test
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import assert from "node:assert/strict";
import { createServer as createHttpServer } from "node:http";
import { after, beforeEach, test } from "node:test";
import { WebSocketServer } from "ws";

import { Platform } from "../src/platform.js";
import { createServer } from "../src/server.js";

let draft;
let logins;
let validToken;
/** 테스트 플레이 방에 들어온 연결로 할 일 */
let room;
let left;
const http = createHttpServer(async (req, res) => {
  let body = "";
  for await (const chunk of req) body += chunk;
  const reply = (status, data, msg = "", headers = {}) => {
    res.writeHead(status, { "Content-Type": "application/json", ...headers });
    res.end(JSON.stringify({ resultCode: `${status}-1`, msg, data }));
  };

  if (req.url === "/api/v1/members/login") {
    logins++;
    validToken = `key${logins} access${logins}`;
    return reply(200, {}, "", {
      "Set-Cookie": [
        `apiKey=key${logins}; HttpOnly`,
        `accessToken=access${logins}; HttpOnly`,
      ],
    });
  }
  if (req.headers.authorization !== `Bearer ${validToken}`)
    return reply(401, null, "로그인 후 이용해 주세요.");
  if (req.url === "/api/v1/game-apps") return; // 답하지 않는 백엔드
  if (req.url === "/api/v1/ws-tickets") {
    const { gameAppId, draft } = JSON.parse(body);
    return gameAppId === 7 && draft === true
      ? reply(200, { ticket: "t1", expiresInSeconds: 30 })
      : reply(403, null, "게임 주인만 테스트 플레이를 할 수 있습니다.");
  }
  if (req.url !== "/api/v1/game-apps/7/draft")
    return reply(404, null, "없는 게임입니다.");
  if (req.method === "PUT") {
    const { title, description, ...rest } = JSON.parse(body);
    draft = {
      ...draft,
      ...rest,
      game: { ...draft.game, title, description },
      scriptError: rest.place.script.includes("((") ? "server.js:1" : null,
    };
  }
  reply(200, draft);
});
new WebSocketServer({ server: http }).on("connection", (socket, req) => {
  if (req.url !== "/ws/play?ticket=t1") return socket.close(4001, "입장권");
  left = new Promise((resolve) => socket.on("close", resolve));
  room(socket, (msg) => socket.send(JSON.stringify(msg)));
});
await new Promise((resolve) => http.listen(0, "127.0.0.1", resolve));
after(() => {
  http.close();
  http.closeAllConnections();
});
const apiUrl = `http://127.0.0.1:${http.address().port}`;

let call;
beforeEach(async () => {
  logins = 0;
  validToken = null;
  draft = {
    game: { id: 7, title: "게임", description: "설명", status: "DRAFT" },
    place: {
      dimension: "3d",
      parts: [
        { id: "base", name: "바닥", position: [0, 0, 0], size: [9, 1, 9] },
      ],
      script: "print(1);\nprint(2);",
      modules: [{ name: "shop", code: "return 1;" }],
    },
    allowedHosts: ["api.example.com"],
    savedAt: "2026-12-23T10:00:00",
    scriptError: null,
  };
  const platform = new Platform({
    apiUrl,
    username: "u",
    password: "p",
    timeoutMs: 300,
  });
  const client = new Client({ name: "test", version: "1" });
  const [a, b] = InMemoryTransport.createLinkedPair();
  await createServer(platform, { webUrl: "http://localhost:3000" }).connect(a);
  await client.connect(b);
  call = async (name, args = {}) => {
    const { content, isError } = await client.callTool({
      name,
      arguments: args,
    });
    const text = content.at(-1).text;
    if (isError) return { error: text };
    try {
      return JSON.parse(text);
    } catch {
      return text;
    }
  };
});

test("한꺼번에 불러도 바꾼 것이 서로 지워지지 않고, 로그인은 한 번만 한다", async () => {
  const add = (name) =>
    call("update_parts", {
      gameId: 7,
      add: [{ name, position: [0, 5, 0], size: [2, 2, 2] }],
    });
  await Promise.all([
    add("용암"),
    add("골"),
    call("edit_script", {
      gameId: 7,
      file: "server",
      oldText: "print(1)",
      newText: "print('$&')",
    }),
    call("update_game_info", { gameId: 7, title: "새 이름" }),
  ]);

  assert.deepEqual(
    draft.place.parts.map((part) => part.name),
    ["바닥", "용암", "골"],
  );
  assert.equal(draft.place.script, "print('$&');\nprint(2);");
  assert.equal(draft.game.title, "새 이름");
  assert.equal(draft.game.description, "설명");
  // 도구로 다루지 않는 값은 그대로 남아야 한다
  assert.deepEqual(draft.allowedHosts, ["api.example.com"]);
  assert.equal(draft.baseSavedAt, "2026-12-23T10:00:00");
  assert.equal(logins, 1);
});

test("읽지 않았거나 읽은 뒤에 바뀐 스크립트는 덮어쓰거나 지우지 않는다", async () => {
  const save = (code) =>
    call("save_script", { gameId: 7, file: "shop.js", code });

  assert.match((await save("return 2;")).error, /get_script/);
  assert.match(
    (await call("delete_module", { gameId: 7, file: "shop" })).error,
    /get_script/,
  );

  assert.equal(
    await call("get_script", { gameId: 7, file: "shop" }),
    "return 1;",
  );
  draft.place.modules[0].code = "return '사람이 고침';";
  assert.match((await save("return 2;")).error, /get_script/);
  assert.equal(draft.place.modules[0].code, "return '사람이 고침';");

  await call("get_script", { gameId: 7, file: "shop" });
  assert.equal((await save("return 2;")).saved, true);
  // 내가 저장한 내용은 다시 읽지 않아도 안다
  assert.equal((await save("return 3;")).saved, true);
  assert.deepEqual(draft.place.modules, [{ name: "shop", code: "return 3;" }]);

  assert.equal(
    (await call("delete_module", { gameId: 7, file: "shop" })).saved,
    true,
  );
  assert.deepEqual(draft.place.modules, []);
});

test("없는 이름으로 저장하면 모듈을 만들고, 문법 오류를 알려 준다", async () => {
  await call("save_script", { gameId: 7, file: "점수", code: "return {};" });
  assert.deepEqual(draft.place.modules.at(-1), {
    name: "점수",
    code: "return {};",
  });

  const saved = await call("edit_script", {
    gameId: 7,
    file: "server",
    oldText: "print(2);",
    newText: "print((2);",
  });
  assert.equal(saved.scriptError, "server.js:1");
});

test("바꿀 글이 없거나 여러 곳이면 고치지 않는다", async () => {
  const edit = (oldText) =>
    call("edit_script", { gameId: 7, file: "server", oldText, newText: "x" });

  assert.match((await edit("없는 글")).error, /찾지 못했습니다/);
  assert.match((await edit("print")).error, /2곳/);
  assert.equal(draft.place.script, "print(1);\nprint(2);");
});

test("블록 하나라도 잘못되면 아무것도 바꾸지 않는다", async () => {
  const before = structuredClone(draft.place.parts);

  const missing = await call("update_parts", {
    gameId: 7,
    remove: ["base"],
    update: [{ id: "없음", color: "#ff0000" }],
  });
  assert.match(missing.error, /없음/);
  // 백엔드는 잘못된 색을 말없이 회색으로 바꾸므로 여기서 막는다
  const badColor = await call("update_parts", {
    gameId: 7,
    update: [{ id: "base", color: "red" }],
  });
  assert.match(badColor.error, /#rrggbb/);
  assert.deepEqual(draft.place.parts, before);
});

test("블록의 모양과 앞뒤 순서, 맵의 배경색을 바꾼다", async () => {
  const update = (change) =>
    call("update_parts", { gameId: 7, update: [{ id: "base", ...change }] });

  assert.equal((await update({ shape: "Ball", layer: -1 })).saved, true);
  assert.equal(draft.place.parts[0].shape, "Ball");
  assert.equal(draft.place.parts[0].layer, -1);
  // 백엔드는 모르는 모양을 말없이 상자로, 범위 밖 순서를 끝값으로 바꾸므로 여기서 막는다
  assert.ok((await update({ shape: "Cone" })).error);
  assert.ok((await update({ layer: 11 })).error);

  const game = await call("update_game_info", {
    gameId: 7,
    skyColor: "#102030",
  });
  assert.equal(game.skyColor, "#102030");
  // 이름만 바꿀 때 배경색은 그대로 남는다
  await call("update_game_info", { gameId: 7, title: "새 이름" });
  assert.equal(draft.place.skyColor, "#102030");
});

test("다른 곳에서 로그인해 토큰이 풀리면 다시 로그인한다", async () => {
  await call("get_game", { gameId: 7 });
  validToken = "다른 곳에서 로그인";
  assert.equal((await call("get_game", { gameId: 7 })).title, "게임");
  assert.equal(logins, 2);
  assert.match((await call("get_game", { gameId: 8 })).error, /없는 게임/);
});

test("긴 스크립트는 나눠 읽고, 끝까지 읽어야 덮어쓸 수 있다", async () => {
  const code = "// 가나다라마바사\n".repeat(2500) + "x".repeat(20_000);
  draft.place.script = code;
  const read = (page) =>
    call("get_script", { gameId: 7, file: "server", page });
  const save = () =>
    call("save_script", { gameId: 7, file: "server", code: "print(3);" });

  const pages = [];
  for (let page = 1; page <= 4; page++) {
    assert.match((await save()).error, /get_script/);
    pages.push(await read(page));
    assert.ok(pages.at(-1).length <= 15_000);
  }
  assert.equal(pages.join(""), code);
  assert.match((await read(5)).error, /4쪽까지/);
  assert.equal((await save()).saved, true);
});

test("블록은 처음 값을 빼고 짧게 준다", async () => {
  Object.assign(draft.place.parts[0], {
    kind: "Part",
    shape: "Block",
    transparency: 0,
    layer: 0,
    canCollide: false,
    text: "",
    locked: false,
  });

  const { parts } = await call("get_parts", { gameId: 7 });
  assert.deepEqual(parts, [
    {
      id: "base",
      name: "바닥",
      position: [0, 0, 0],
      size: [9, 1, 9],
      canCollide: false,
    },
  ]);
});

test("답이 없으면 이미 처리됐을 수 있다고 알리고, 꺼져 있으면 꺼져 있다고 알린다", async () => {
  const { error } = await call("create_game", { title: "새 게임" });
  assert.match(error, /이미 처리됐을 수도/);

  // 잠깐 열었다 닫아 비어 있는 포트를 구한다
  const closed = createHttpServer();
  await new Promise((resolve) => closed.listen(0, resolve));
  const { port } = closed.address();
  await new Promise((resolve) => closed.close(resolve));
  const off = new Platform({
    apiUrl: `http://localhost:${port}`,
    username: "u",
    password: "p",
  });
  await assert.rejects(off.call("GET", "/"), /켜져 있는지/);
});

test("스크립트 API 설명을 읽을 수 있다", async () => {
  assert.match(await call("get_script_api"), /onTouched/);
});

test("내 컴퓨터가 아닌 서버에는 연결하지 않는다", () => {
  for (const url of ["https://example.com", "http://localhost.example.com"])
    assert.throws(
      () => new Platform({ apiUrl: url, username: "u", password: "p" }),
      /내 컴퓨터/,
    );
});

const init = { t: "init", scriptStopped: false, players: [{ id: "u1" }] };
const log = (level, text) => ({ t: "log", level, text });

test("초안을 실행해 오류와 print 를 나눠 모으고, 끝나면 방에서 나간다", async () => {
  room = (_, send) => {
    send(init);
    for (let i = 0; i < 150; i++) send(log("info", `줄 ${i}`));
    send(log("error", "join 중 오류: x is not defined"));
    send(log("error", "join 중 오류: x is not defined"));
    send({ t: "msg", text: "어서 오세요" });
    send({ t: "screenText", text: "3" });
    send({ t: "screenText", text: "2" });
    send({ t: "tick" });
    send({ t: "scriptStopped" });
  };
  const result = await call("test_draft", { gameId: 7, seconds: 1 });

  assert.deepEqual(result.errors, ["join 중 오류: x is not defined (2번)"]);
  assert.equal(result.prints.length, 100);
  assert.equal(result.dropped, 50);
  assert.deepEqual(result.messages, ["어서 오세요"]);
  assert.equal(result.screenText, "2");
  assert.equal(result.scriptStopped, true);
  assert.equal(result.warning, undefined);
  assert.equal(result.closedEarly, undefined);
  await left;
});

test("이미 열려 있던 방이면 시작할 때의 로그가 빠졌을 수 있다고 알린다", async () => {
  room = (_, send) => send({ ...init, players: [{ id: "u1" }, { id: "u2" }] });
  const { warning } = await call("test_draft", { gameId: 7, seconds: 1 });
  assert.match(warning, /이미 테스트 플레이 중/);
});

test("방이 먼저 닫히면 그때까지 모은 것과 이유를 주고, 들어가지 못하면 실패로 알린다", async () => {
  room = (socket, send) => {
    send(init);
    send(log("info", "시작"));
    socket.close(1008, "비공개로 바뀌었습니다");
  };
  const result = await call("test_draft", { gameId: 7, seconds: 30 });
  assert.deepEqual(result.prints, ["시작"]);
  assert.equal(result.closedEarly, "비공개로 바뀌었습니다");

  room = (socket) => socket.close(1011, "방을 열지 못했습니다");
  const failed = await call("test_draft", { gameId: 7 });
  assert.match(failed.error, /방을 열지 못했습니다/);

  assert.match((await call("test_draft", { gameId: 8 })).error, /주인만/);
});
