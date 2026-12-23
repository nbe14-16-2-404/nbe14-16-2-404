// 플랫폼 백엔드 API 호출. 처음 부를 때 로그인하고, 로그인이 풀리면 한 번 다시 로그인한다.

const LOCAL_HOSTS = ["localhost", "127.0.0.1", "[::1]"];

/** 백엔드가 요청을 거절했거나 연결하지 못했다. message 를 Claude 에게 그대로 보여 준다 */
export class PlatformError extends Error {}

export class Platform {
  #token = null;
  #loggingIn = null;

  constructor({ apiUrl, username, password, timeoutMs = 30_000 }) {
    // 비밀번호를 설정에 적어 쓰는 방식이라 내 컴퓨터의 개발 서버에만 연결한다
    if (!LOCAL_HOSTS.includes(new URL(apiUrl).hostname))
      throw new Error(
        `내 컴퓨터의 서버에만 연결할 수 있습니다 (localhost): ${apiUrl}`,
      );
    if (!username || !password)
      throw new Error(
        "PLATFORM_USERNAME 과 PLATFORM_PASSWORD 를 설정해 주세요",
      );
    this.apiUrl = apiUrl;
    this.username = username;
    this.password = password;
    this.timeoutMs = timeoutMs;
  }

  /** @returns 응답(RsData)의 data */
  async call(method, path, body) {
    const token = await this.#login();
    let res = await this.#fetch(method, path, body, token);
    if (res.status === 401) {
      // 다른 곳에서 같은 계정으로 로그인하면 지금 토큰은 못 쓰게 된다
      if (this.#token === token) this.#token = null;
      res = await this.#fetch(method, path, body, await this.#login());
    }
    return this.#unwrap(res);
  }

  /** 한꺼번에 여러 번 불려도 로그인은 한 번만 한다. 로그인할 때마다 앞의 토큰이 못 쓰게 되기 때문이다 */
  async #login() {
    if (this.#token) return this.#token;
    this.#loggingIn ??= this.#requestToken().finally(() => {
      this.#loggingIn = null;
    });
    return this.#loggingIn;
  }

  async #requestToken() {
    const { username, password } = this;
    const res = await this.#fetch("POST", "/api/v1/members/login", {
      username,
      password,
    });
    await this.#unwrap(res);
    const cookies = Object.fromEntries(
      res.headers.getSetCookie().map((cookie) => {
        const [pair] = cookie.split(";");
        const at = pair.indexOf("=");
        return [pair.slice(0, at), pair.slice(at + 1)];
      }),
    );
    if (!cookies.apiKey || !cookies.accessToken)
      throw new PlatformError("로그인 응답에 토큰이 없습니다");
    this.#token = `${cookies.apiKey} ${cookies.accessToken}`;
    return this.#token;
  }

  async #fetch(method, path, body, token) {
    const headers = {};
    if (body !== undefined) headers["Content-Type"] = "application/json";
    if (token) headers.Authorization = `Bearer ${token}`;
    try {
      return await fetch(new URL(path, this.apiUrl), {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        signal: AbortSignal.timeout(this.timeoutMs),
      });
    } catch (e) {
      // 요청이 간 뒤에 답만 못 받았을 수 있다. 그냥 다시 하면 게임이 두 개 생길 수 있으므로 먼저 확인하게 한다
      if (e.cause?.code !== "ECONNREFUSED")
        throw new PlatformError(
          "백엔드의 답을 받지 못했습니다. 요청이 이미 처리됐을 수도 있으니, 다시 하기 전에 list_games 나 get_game 으로 확인해 주세요",
        );
      throw new PlatformError(
        `백엔드(${this.apiUrl})에 연결할 수 없습니다. 서버가 켜져 있는지 확인해 주세요`,
      );
    }
  }

  async #unwrap(res) {
    const rs = await res.json().catch(() => null);
    if (res.ok && rs) return rs.data;
    throw new PlatformError(
      rs?.msg
        ? `${rs.msg} (${rs.resultCode})`
        : `요청을 처리하지 못했습니다 (HTTP ${res.status})`,
    );
  }
}
