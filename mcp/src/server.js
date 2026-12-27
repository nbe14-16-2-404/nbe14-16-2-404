// Claude 에게 주는 도구들. 발행, 게임 삭제, 비밀키, 허용 도메인은 일부러 넣지 않았다. 사람이 에디터에서 확인하고 한다.
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { randomUUID } from "node:crypto";
import { readFile } from "node:fs/promises";
import { z } from "zod";

import { Drafts, listScripts } from "./drafts.js";
import { PlatformError } from "./platform.js";
import { testPlay } from "./test-play.js";

// 에디터의 자동완성과 같은 파일을 읽는다. 그래서 스크립트 API 가 바뀌어도 따로 고칠 것이 없다
const SCRIPT_API = new URL(
  "../../front/public/studio/script-api.d.ts",
  import.meta.url,
);
const PARTS_PER_PAGE = 100;
// 백엔드 Part.java 의 처음 값. 대부분의 블록이 이 값이라 결과에서 뺀다
const PART_DEFAULTS = {
  kind: "Part",
  shape: "Block",
  transparency: 0,
  layer: 0,
  canCollide: true,
  text: "",
  locked: false,
};
const compact = (part) =>
  Object.fromEntries(
    Object.entries(part).filter(([key, v]) => PART_DEFAULTS[key] !== v),
  );

const INSTRUCTIONS = `로블록스와 비슷한 게임 제작 플랫폼의 게임을 만들고 고친다. 게임은 블록으로 된 맵과 서버에서 실행되는 JavaScript(server.js 와 모듈)로 이루어진다.

- 스크립트를 쓰기 전에 get_script_api 를 읽는다. 브라우저나 Node 의 기능은 쓸 수 없고, 거기 있는 것만 쓸 수 있다.
- y 가 위쪽이다. position 은 블록의 중심이고 size 는 전체 길이다. 블록은 회전하지 않는다. 공과 원기둥도 부딪힐 때는 size 크기의 상자로 판정한다.
- 캐릭터는 가로 2, 키 4, 깊이 2이다. 걷는 속도는 1초에 16, 점프 높이는 약 4, 제자리 높이로 건너뛸 수 있는 거리는 약 11이다.
- 3d 게임은 시작할 때 -z 쪽을 바라본다. W 를 누르면 -z, D 를 누르면 +x 로 간다. 처음 보여 줄 것과 코스는 시작 지점의 -z 쪽에 둔다.
- kind 가 Spawn 인 블록 위에서 시작한다. y 가 -80 보다 낮아지면 시작 지점으로 돌아간다.
- 2d 게임은 옆에서 본다. 모든 블록의 z 는 0 이다. 앞뒤 순서는 layer 로 정한다.
- locked 인 블록은 사용자가 움직이지 않게 잠근 것이다. 바꾸거나 지우기 전에 사용자에게 묻는다.
- 여기서 바꾸는 것은 초안이다. 이미 공개한 게임은 바뀌지 않는다. 발행은 사용자가 에디터에서 직접 한다.
- 스크립트를 바꾼 뒤에는 test_draft 로 실행해 보고, 오류가 있으면 고친 뒤 다시 실행한다. 캐릭터가 가만히 서 있으므로 닿기, 클릭, 키 입력처럼 플레이해야 실행되는 코드의 오류는 나오지 않는다. 마치면 사용자에게 테스트 플레이 주소를 알려 주고, 확인하지 못한 것을 말한다.
- 에디터를 열어 둔 사용자는 새로고침해야 바뀐 내용이 보인다. 새로고침하지 않고 저장하면 에디터가 덮어쓸지 묻는데, 덮어쓰면 여기서 바꾼 것이 지워진다.
- 저장이 409-11로 거절되면 그사이 에디터에서 먼저 저장한 것이다. 바뀐 내용을 다시 읽고 고친다.`;

const vec3 = (min, max) => z.array(z.number().min(min).max(max)).length(3);
const color = z
  .string()
  .regex(/^#[0-9a-fA-F]{6}$/, "'#rrggbb' 형식이어야 합니다");
const partFields = {
  name: z.string().min(1).max(50).describe("스크립트에서 찾는 이름"),
  kind: z.enum(["Part", "Spawn"]).describe("Spawn 은 플레이어가 나타나는 지점"),
  position: vec3(-5000, 5000).describe("중심 [x, y, z]"),
  size: vec3(0.1, 2000).describe("가로, 높이, 깊이 [x, y, z]"),
  shape: z
    .enum(["Block", "Ball", "Cylinder"])
    .describe("상자, 공, 세워 둔 원기둥"),
  color,
  transparency: z.number().min(0).max(1).describe("0 불투명, 1 안 보임"),
  layer: z
    .number()
    .int()
    .min(-10)
    .max(10)
    .describe("2d 에서 그리는 순서. 클수록 앞에 보이고 캐릭터는 0이다"),
  canCollide: z.boolean().describe("false 면 통과할 수 있다"),
  text: z.string().max(80).describe("앞뒷면에 쓰는 글자. Block 에서만 보인다"),
  locked: z.boolean().describe("에디터에서 실수로 옮기지 않게 잠근다"),
};
const { position, size, ...restFields } = partFields;
const newPart = z.strictObject({
  position,
  size,
  ...z.object(restFields).partial().shape,
});
const partChange = z.strictObject({
  id: z.string(),
  ...z.object(partFields).partial().shape,
});

const gameId = z.number().int().positive().describe("게임 번호");
const file = z
  .string()
  .min(1)
  .describe("파일 이름. server 는 시작 스크립트, 나머지는 모듈");

export function createServer(platform, { webUrl }) {
  const server = new McpServer(
    { name: "game-studio", version: "0.1.0" },
    { instructions: INSTRUCTIONS },
  );
  const drafts = new Drafts(platform);

  const tool = (name, config, run) =>
    server.registerTool(name, config, async (args) => {
      try {
        const result = await run(args);
        const texts = Array.isArray(result) ? result : [result];
        return {
          content: texts.map((value) => ({
            type: "text",
            text: typeof value === "string" ? value : JSON.stringify(value),
          })),
        };
      } catch (e) {
        if (!(e instanceof PlatformError)) throw e;
        return { isError: true, content: [{ type: "text", text: e.message }] };
      }
    });
  const readTool = (name, description, inputSchema, run) =>
    tool(
      name,
      { description, inputSchema, annotations: { readOnlyHint: true } },
      run,
    );
  const writeTool = (name, description, inputSchema, run, destructive = true) =>
    tool(
      name,
      {
        description,
        inputSchema,
        annotations: { readOnlyHint: false, destructiveHint: destructive },
      },
      run,
    );

  const links = (id) => ({
    editorUrl: new URL(`/studio/editor.html?game=${id}`, webUrl).href,
    testPlayUrl: new URL(`/play/${id}?draft=1`, webUrl).href,
  });
  const summary = (draft) => ({
    gameId: draft.game.id,
    title: draft.game.title,
    description: draft.game.description,
    dimension: draft.place.dimension,
    skyColor: draft.place.skyColor,
    status: draft.game.status,
    partCount: draft.place.parts.length,
    files: listScripts(draft.place).map(({ name, code }) => ({
      name,
      chars: code.length,
    })),
    allowedHosts: draft.allowedHosts,
    savedAt: draft.savedAt,
    scriptError: draft.scriptError,
    ...links(draft.game.id),
  });
  /** 저장한 뒤 알려 줄 것. 문법 오류가 있어도 저장은 되므로 꼭 함께 보여 준다 */
  const saved = (draft, extra) => ({
    saved: true,
    scriptError: draft.scriptError,
    ...extra,
    testPlayUrl: links(draft.game.id).testPlayUrl,
  });

  readTool(
    "get_script_api",
    "게임 스크립트에서 쓸 수 있는 기능 전체(TypeScript 선언). 스크립트를 쓰기 전에 읽는다",
    {},
    () => readFile(SCRIPT_API, "utf8"),
  );

  readTool(
    "list_games",
    "내가 만든 게임 목록. 최근에 만든 순으로 한 쪽에 20개",
    { page: z.number().int().positive().default(1) },
    async ({ page }) => {
      const { content, pageable } = await platform.call(
        "GET",
        `/api/v1/game-apps/mine?page=${page}`,
      );
      return {
        games: content.map(
          ({ id, title, dimension, status, publishedVersion }) => ({
            gameId: id,
            title,
            dimension,
            status,
            publishedVersion,
          }),
        ),
        pageable,
      };
    },
  );

  readTool(
    "list_templates",
    "새 게임을 만들 때 복사해서 시작할 수 있는 완성된 예시 게임",
    {},
    async () => ({
      templates: await platform.call("GET", "/api/v1/game-apps/templates"),
    }),
  );

  writeTool(
    "create_game",
    "새 게임을 만든다. template 을 주면 그 예시를 복사하고, 없으면 바닥과 시작 지점만 있는 빈 맵으로 시작한다. 발행 전이라 나만 볼 수 있다",
    {
      title: z.string().trim().min(1).max(40),
      description: z.string().max(500).default(""),
      dimension: z.enum(["2d", "3d"]).default("3d"),
      template: z.string().optional().describe("list_templates 의 name"),
    },
    async ({ template, dimension, ...rest }) => {
      const game = await platform.call("POST", "/api/v1/game-apps", {
        ...rest,
        ...(template ? { template } : { dimension }),
      });
      return summary(await drafts.read(game.id));
    },
    false,
  );

  readTool(
    "get_game",
    "게임의 정보: 이름, 설명, 배경색, 파일 목록, 블록 수, 문법 오류, 에디터와 테스트 플레이 주소",
    { gameId },
    async ({ gameId }) => summary(await drafts.read(gameId)),
  );

  readTool(
    "get_parts",
    `맵의 블록. 한 쪽에 ${PARTS_PER_PAGE}개. 처음 값과 같은 것은 뺀다: ${JSON.stringify(PART_DEFAULTS)}`,
    {
      gameId,
      name: z.string().optional().describe("이 이름의 블록만"),
      page: z.number().int().positive().default(1),
    },
    async ({ gameId, name, page }) => {
      const { place } = await drafts.read(gameId);
      const parts = place.parts.filter((p) => !name || p.name === name);
      return {
        total: parts.length,
        pages: Math.ceil(parts.length / PARTS_PER_PAGE),
        parts: parts
          .slice((page - 1) * PARTS_PER_PAGE, page * PARTS_PER_PAGE)
          .map(compact),
      };
    },
  );

  writeTool(
    "update_parts",
    "맵의 블록을 한 번에 지우고, 고치고, 더한다. 하나라도 잘못되면 아무것도 바뀌지 않는다",
    {
      gameId,
      add: z.array(newPart).default([]).describe("새 블록"),
      update: z
        .array(partChange)
        .default([])
        .describe("고칠 블록의 id 와 바꿀 값만"),
      remove: z.array(z.string()).default([]).describe("지울 블록의 id"),
    },
    async ({ gameId, add, update, remove }) => {
      const added = add.map((part) => ({ id: randomUUID(), ...part }));
      const draft = await drafts.edit(gameId, ({ place }) => {
        const byId = new Map(place.parts.map((part) => [part.id, part]));
        const missing = [...remove, ...update.map(({ id }) => id)].filter(
          (id) => !byId.has(id),
        );
        if (missing.length)
          throw new PlatformError(
            `없는 블록입니다: ${missing.join(", ")}. get_parts 로 id 를 확인해 주세요`,
          );
        for (const change of update) Object.assign(byId.get(change.id), change);
        const removed = new Set(remove);
        place.parts = [
          ...place.parts.filter(({ id }) => !removed.has(id)),
          ...added,
        ];
      });
      return saved(draft, {
        addedIds: added.map(({ id }) => id),
        partCount: draft.place.parts.length,
      });
    },
  );

  readTool(
    "get_script",
    "스크립트 파일 하나의 코드. 길면 여러 쪽으로 나눠 주고, 몇 쪽인지 앞에 알려 준다",
    { gameId, file, page: z.number().int().positive().default(1) },
    async ({ gameId, file, page }) => {
      const { code, pages } = await drafts.readScript(gameId, file, page);
      return pages === 1 ? code : [`[${page}/${pages}쪽]`, code];
    },
  );

  writeTool(
    "save_script",
    "스크립트 파일을 통째로 저장한다. 없는 이름이면 새 모듈을 만든다. 있는 파일은 먼저 get_script 로 끝까지 읽어야 한다. 긴 파일은 edit_script 가 낫다. 모듈은 server.js 에서 require('이름') 으로 부르고, return 한 값을 돌려준다",
    { gameId, file, code: z.string() },
    async ({ gameId, file, code }) =>
      saved(await drafts.saveScript(gameId, file, code)),
  );

  writeTool(
    "edit_script",
    "스크립트의 한 곳만 바꾼다. oldText 는 파일에 딱 한 번 나와야 한다",
    { gameId, file, oldText: z.string().min(1), newText: z.string() },
    async ({ gameId, file, oldText, newText }) =>
      saved(await drafts.editScript(gameId, file, oldText, newText)),
  );

  writeTool(
    "delete_module",
    "모듈 파일을 지운다. 되돌릴 수 없다",
    { gameId, file },
    async ({ gameId, file }) => saved(await drafts.deleteModule(gameId, file)),
  );

  // 게임을 고치지는 않지만, 스크립트가 테스트용 저장값을 바꾸고 외부 요청을 보낼 수 있어 읽기 도구로 두지 않는다
  writeTool(
    "test_draft",
    "초안을 몇 초 동안 실제로 실행하고 스크립트의 오류, print, 플레이어에게 보낸 메시지를 돌려준다. 플레이어 한 명이 들어가 시작 지점에 가만히 서 있는다. errors 가 비어 있어야 정상이다. scriptStopped 는 무한 반복 등으로 서버가 스크립트를 강제로 멈췄다는 뜻이다. 스크립트가 저장하는 값은 테스트용 저장소에 남는다",
    {
      gameId,
      seconds: z
        .number()
        .int()
        .min(1)
        .max(30)
        .default(5)
        .describe("실행할 시간. 타이머를 확인하려면 그보다 길게"),
    },
    async ({ gameId, seconds }) => ({
      ...(await testPlay(platform, gameId, seconds)),
      testPlayUrl: links(gameId).testPlayUrl,
    }),
    false,
  );

  writeTool(
    "update_game_info",
    "게임의 이름, 설명, 배경색을 바꾼다",
    {
      gameId,
      title: z.string().trim().min(1).max(40).optional(),
      description: z.string().max(500).optional(),
      skyColor: color.optional().describe("맵의 배경(하늘) 색"),
    },
    async ({ gameId, title, description, skyColor }) =>
      summary(
        await drafts.edit(gameId, (draft) => {
          draft.title = title ?? draft.title;
          draft.description = description ?? draft.description;
          draft.place.skyColor = skyColor ?? draft.place.skyColor;
        }),
      ),
  );

  return server;
}
