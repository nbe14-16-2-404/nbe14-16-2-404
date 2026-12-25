// 에디터가 쓰는 백엔드 API 호출.
//
// 이 파일은 프론트와 같은 주소에서 열리고, /api/* 는 next.config.ts 의 rewrites 가 백엔드로 넘긴다.
// 그래서 로그인 쿠키가 저절로 함께 가고, 토큰을 직접 다룰 필요가 없다.

const gameId = new URLSearchParams(location.search).get("game");

/** 주소에 게임 번호가 제대로 있는지. 없으면 API 를 부를 필요도 없다 */
export const hasGameId = /^\d+$/.test(gameId ?? "");

const BASE = `/api/v1/game-apps/${gameId}`;

/**
 * 응답(RsData)을 벗겨 성공이면 { data }, 실패면 { error: { resultCode, msg } } 를 돌려준다. 예외는 던지지 않는다.
 */
async function call(method, path, body) {
  try {
    const res = await fetch(BASE + path, {
      method,
      headers: body === undefined ? {} : { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    const rs = await res.json();
    if (res.ok) return { data: rs.data };
    if (rs.resultCode) return { error: rs };
    return {
      error: { resultCode: "500-0", msg: "요청을 처리하지 못했습니다." },
    };
  } catch {
    // 서버가 꺼져 있거나, 프록시가 JSON 이 아닌 오류 화면을 준 경우
    return {
      error: {
        resultCode: "503-0",
        msg: "서버에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.",
      },
    };
  }
}

export const getDraft = () => call("GET", "/draft");
export const saveDraft = (draft) => call("PUT", "/draft", draft);
/** @param baseSavedAt 발행하려는 초안의 savedAt. 그사이 다른 곳에서 저장했으면 409-11 */
export const publish = (baseSavedAt) =>
  call("POST", "/publish", { baseSavedAt });
export const getTestData = () => call("GET", "/draft/datastore");
export const clearTestData = () => call("DELETE", "/draft/datastore");
export const getVersions = () => call("GET", "/versions");
export const getVersion = (version) => call("GET", `/versions/${version}`);
export const getSecrets = () => call("GET", "/secrets");
export const putSecret = (name, value) =>
  call("PUT", `/secrets/${encodeURIComponent(name)}`, { value });
export const deleteSecret = (name) =>
  call("DELETE", `/secrets/${encodeURIComponent(name)}`);
export const getProducts = () => call("GET", "/products");
export const addProduct = (product) => call("POST", "/products", product);
export const getScriptErrors = () => call("GET", "/script-errors");
export const clearScriptErrors = () => call("DELETE", "/script-errors");
