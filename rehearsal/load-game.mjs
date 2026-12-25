// 이 폴더의 게임을 로컬 서버에 넣고 발행하고, 시연용 코인을 지급한다. 로컬 시드 계정만 쓴다. 사용법은 README.md
// 실행: node rehearsal/load-game.mjs
import { readFileSync } from "node:fs";

const API = "http://localhost:8080/api/v1";
const TITLE = "콩콩 점프 대모험";
const DESCRIPTION =
  "물음표 상자를 치고 적을 밟으며 깃발까지 달리는 2D 점프 게임";
const COINS = 100;

const read = (name) => readFileSync(new URL(name, import.meta.url), "utf8");
let cookie = "";

async function call(method, path, body, headers) {
  const res = await fetch(API + path, {
    method,
    headers: { "Content-Type": "application/json", Cookie: cookie, ...headers },
    body: body && JSON.stringify(body),
  });
  const json = await res.json();
  if (!res.ok) throw new Error(`${method} ${path}: ${json.msg}`);
  const cookies = res.headers.getSetCookie();
  if (cookies.length) cookie = cookies.map((c) => c.split(";")[0]).join("; ");
  return json.data;
}

/** 로컬 시드 계정으로 로그인하고 회원 번호를 돌려준다 */
async function login(username) {
  cookie = "";
  const { item } = await call("POST", "/members/login", {
    username,
    password: "1234",
  });
  return item.id;
}

await login("user1");
const { id } = await call("POST", "/game-apps", {
  title: TITLE,
  dimension: "2d",
});
const draft = await call("GET", `/game-apps/${id}/draft`);
await call("PUT", `/game-apps/${id}/draft`, {
  title: TITLE,
  description: DESCRIPTION,
  allowedHosts: [],
  place: {
    ...draft.place,
    ...JSON.parse(read("map.json")),
    script: read("server.js"),
    modules: [{ name: "shapes", code: read("shapes.js") }],
  },
  baseSavedAt: draft.savedAt,
});
await call("POST", `/game-apps/${id}/products`, {
  code: "JUMP_SHOES",
  name: "점프 신발",
  price: 30,
});
await call("POST", `/game-apps/${id}/publish`);

const buyers = [await login("user2"), await login("user3")];
await login("admin");
for (const memberId of buyers)
  await call(
    "POST",
    `/adm/members/${memberId}/coin-grants`,
    { amount: COINS, memo: "시연용" },
    { "Idempotency-Key": crypto.randomUUID() },
  );

console.log(`user2, user3에게 ${COINS}코인씩 지급했습니다.`);
console.log(`플레이: http://localhost:3000/play/${id}`);
console.log(`에디터: http://localhost:3000/studio/editor.html?game=${id}`);
