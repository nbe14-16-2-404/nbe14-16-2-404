// 초안 읽기와 고치기. 백엔드는 초안을 통째로만 저장하므로, 최신 초안을 읽어 바꿀 곳만 바꾼 뒤 저장한다.
import { PlatformError } from "./platform.js";

const SERVER = "server";
// Claude Code 는 도구 결과가 너무 길면 받지 않는다. 한글은 한 글자가 한 토큰쯤이라 넉넉히 줄여 잡았다
const CHARS_PER_PAGE = 15_000;

export class Drafts {
  /** `게임번호/파일` -> Claude 가 마지막으로 본 코드 */
  #seen = new Map();
  /** `게임번호/파일` -> 여러 쪽으로 나눠 읽는 중인 코드와, 읽은 쪽 */
  #reading = new Map();
  /** 게임번호 -> 앞서 시작한 고치기. Claude 는 도구를 한꺼번에 여러 개 부르기도 한다 */
  #queues = new Map();

  constructor(platform) {
    this.platform = platform;
  }

  read(gameId) {
    return this.platform.call("GET", `/api/v1/game-apps/${gameId}/draft`);
  }

  /** 긴 코드는 나눠서 준다. 모두 읽어야 본 것으로 친다 */
  async readScript(gameId, file, page) {
    const script = findScript((await this.read(gameId)).place, file);
    if (!script) throw noSuchFile(file);
    const { code } = script;
    const pages = splitPages(code);
    if (page > pages.length)
      throw new PlatformError(
        `${script.name}.js 는 ${pages.length}쪽까지 있습니다`,
      );

    let reading = this.#reading.get(key(gameId, file));
    // 읽는 사이에 바뀌었으면 앞에서 읽은 쪽은 소용없다
    if (reading?.code !== code) reading = { code, read: new Set() };
    reading.read.add(page);
    this.#reading.set(key(gameId, file), reading);
    if (reading.read.size === pages.length) this.#see(gameId, file, code);
    return { code: pages[page - 1], pages: pages.length };
  }

  /** 파일을 통째로 바꾼다. 없는 이름이면 새 모듈을 만든다 */
  saveScript(gameId, file, code) {
    return this.edit(gameId, ({ place }) => {
      const script = findScript(place, file);
      // 사람이 에디터에서 고친 것을 모른 채 덮어쓰지 않게 한다
      if (script && this.#seen.get(key(gameId, file)) !== script.code)
        throw new PlatformError(
          `${script.name}.js 를 아직 읽지 않았거나, 읽은 뒤에 다른 곳에서 바뀌었습니다. get_script 로 지금 내용을 읽고 다시 저장해 주세요`,
        );
      if (script) script.code = code;
      else place.modules.push({ name: normalize(file), code });
    }).then((saved) => {
      this.#see(gameId, file, code);
      return saved;
    });
  }

  /** 한 곳만 바꾼다. 지금 내용에서 찾으므로 다른 곳이 바뀌었어도 안전하다 */
  async editScript(gameId, file, oldText, newText) {
    let wasSeen;
    let after;
    const saved = await this.edit(gameId, ({ place }) => {
      const script = findScript(place, file);
      if (!script) throw noSuchFile(file);
      const count = script.code.split(oldText).length - 1;
      if (count !== 1)
        throw new PlatformError(
          count === 0
            ? `${script.name}.js 에서 바꿀 글을 찾지 못했습니다. get_script 로 지금 내용을 확인해 주세요`
            : `${script.name}.js 에 같은 글이 ${count}곳 있습니다. 앞뒤를 더 넣어 한 곳만 가리키게 해 주세요`,
        );
      wasSeen = this.#seen.get(key(gameId, file)) === script.code;
      // replace 는 newText 의 $& 같은 글자를 다르게 해석하므로 쓰지 않는다
      after = script.code.split(oldText).join(newText);
      script.code = after;
    });
    // 고치기 전 전체를 본 적이 있을 때만, 고친 전체도 안다고 할 수 있다
    if (wasSeen) this.#see(gameId, file, after);
    return saved;
  }

  deleteModule(gameId, file) {
    return this.edit(gameId, ({ place }) => {
      const script = findScript(place, file);
      if (!script) throw noSuchFile(file);
      if (!script.module)
        throw new PlatformError("server.js 는 지울 수 없습니다");
      if (this.#seen.get(key(gameId, file)) !== script.code)
        throw new PlatformError(
          `지우기 전에 get_script 로 ${script.name}.js 의 지금 내용을 확인해 주세요`,
        );
      place.modules = place.modules.filter(
        (module) => module !== script.module,
      );
    });
  }

  /** 최신 초안을 change 로 고쳐 저장한다. 같은 게임은 한 번에 하나씩 한다. 함께 하면 나중 것이 앞의 것을 지운다 */
  edit(gameId, change) {
    const before = this.#queues.get(gameId) ?? Promise.resolve();
    const result = before.then(async () => {
      const draft = await this.read(gameId);
      draft.place.modules ??= [];
      const edited = {
        title: draft.game.title,
        description: draft.game.description,
        place: draft.place,
      };
      change(edited);
      return this.platform.call("PUT", `/api/v1/game-apps/${gameId}/draft`, {
        ...edited,
        allowedHosts: draft.allowedHosts,
        // 읽고 저장하는 사이에 에디터가 저장했으면 백엔드가 거절한다. 이 값을 모르는 백엔드는 무시한다
        baseSavedAt: draft.savedAt,
      });
    });
    this.#queues.set(
      gameId,
      result.catch(() => {}),
    );
    return result;
  }

  #see(gameId, file, code) {
    this.#seen.set(key(gameId, file), code);
  }
}

/** 되도록 줄이 끊기지 않게 나눈다 */
function splitPages(code) {
  const pages = [];
  let rest = code;
  while (rest.length > CHARS_PER_PAGE) {
    const lineEnd = rest.lastIndexOf("\n", CHARS_PER_PAGE - 1) + 1;
    const end = lineEnd || CHARS_PER_PAGE;
    pages.push(rest.slice(0, end));
    rest = rest.slice(end);
  }
  return [...pages, rest];
}

/** server.js 와 모듈을 같은 모양({ name, code })으로 다룬다. code 를 바꾸면 place 에 반영된다 */
export function listScripts(place) {
  return [
    {
      name: SERVER,
      get code() {
        return place.script;
      },
      set code(code) {
        place.script = code;
      },
    },
    ...(place.modules ?? []).map((module) => ({
      module,
      name: module.name,
      get code() {
        return module.code;
      },
      set code(code) {
        module.code = code;
      },
    })),
  ];
}

const findScript = (place, file) =>
  listScripts(place).find(({ name }) => sameName(name, file));

// 백엔드와 같은 규칙: 한글 조합 방식을 맞추고, 대소문자만 다르면 같은 이름으로 본다. "shop.js" 로 불러도 된다
const normalize = (file) => file.trim().normalize("NFC").replace(/\.js$/i, "");
const sameName = (a, b) =>
  normalize(a).toLowerCase() === normalize(b).toLowerCase();
const key = (gameId, file) => `${gameId}/${normalize(file).toLowerCase()}`;
const noSuchFile = (file) =>
  new PlatformError(
    `${normalize(file)}.js 가 없습니다. get_game 으로 파일 목록을 확인해 주세요`,
  );
