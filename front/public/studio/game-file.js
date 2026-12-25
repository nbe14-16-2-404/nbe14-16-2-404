// 게임을 파일 하나로 내보내고 불러오기. 파일의 내용을 만들고 확인하는 부분과, 버튼을 잇는 부분이 있다.
// 비밀키, 상품, 저장값은 화면에 있는 편집 내용이 아니라서 파일에 들어가지 않는다.
import { MAX_PARTS, cleanPart, isColor, isVector } from "./clipboard.js";
import { checkModuleName } from "./script-files.js";

const $ = (id) => document.getElementById(id);

const FORMAT = "studio-game";
const VERSION = 1; // 파일의 모양이 바뀌어 예전 에디터가 읽을 수 없게 되면 올린다
const MAX_BYTES = 10 * 1024 * 1024; // 블록과 코드를 한도까지 채워도 넘지 않는 크기

/** @param content 저장할 때 보내는 모양의 편집 내용 { title, description, allowedHosts, place } */
export function writeGame(content) {
  return JSON.stringify({ format: FORMAT, version: VERSION, ...content });
}

/**
 * 파일의 글을 편집 내용으로 바꾼다. 다른 사람이 준 파일일 수 있어 아는 값만 골라 읽는다.
 * 개수나 길이의 한도는 저장할 때 서버가 확인한다. 블록 수만 여기서 본다. 너무 많으면 저장하기도 전에 화면이 멈춘다.
 * @returns {{ content?: object, error?: string }} 읽을 수 없으면 이유(error)
 */
export function readGame(json) {
  let file;
  try {
    file = JSON.parse(json);
  } catch {
    // 아래에서 게임 파일이 아니라고 알린다
  }
  if (file?.format !== FORMAT)
    return { error: "에디터에서 내보낸 게임 파일이 아닙니다." };
  if (file.version !== VERSION)
    return {
      error: "이 에디터가 읽을 수 없는 버전의 파일입니다.",
    };

  const { place } = file;
  const parts = place?.parts;
  if (!Array.isArray(parts) || typeof place.script !== "string")
    return { error: "맵이나 스크립트가 없는 파일입니다." };
  if (parts.length > MAX_PARTS)
    return { error: `블록은 ${MAX_PARTS}개까지 놓을 수 있습니다.` };
  if (!parts.every((p) => isVector(p?.position) && isVector(p.size)))
    return { error: "자리나 크기가 잘못된 블록이 있습니다." };

  const hosts = readHosts(file.allowedHosts ?? []);
  if (hosts.error) return hosts;

  const modules = readModules(place.modules);
  if (modules.error) return modules;

  const text = (value, max) =>
    typeof value === "string" ? value.slice(0, max) : "";
  const dimension = place.dimension === "2d" ? "2d" : "3d";
  return {
    content: {
      title: text(file.title, 40),
      description: text(file.description, 500),
      allowedHosts: hosts.list,
      place: {
        dimension,
        skyColor: isColor(place.skyColor) ? place.skyColor : undefined,
        parts: readParts(parts, dimension),
        script: place.script,
        modules: modules.list,
      },
    },
  };
}

function readModules(modules = []) {
  if (!Array.isArray(modules)) return { error: "모듈이 잘못된 파일입니다." };
  const list = [];
  for (const item of modules) {
    if (typeof item?.name !== "string" || typeof item.code !== "string")
      return { error: "이름이나 코드가 없는 모듈이 있습니다." };
    const name = item.name.normalize("NFC");
    const problem = checkModuleName(
      name,
      list.map((m) => m.name),
    );
    if (problem) return { error: `모듈 ${name}: ${problem}` };
    list.push({ name, code: item.code });
  }
  return { list };
}

/** 붙여넣기와 달리 id 와 잠금도 그대로 둔다. id 가 없거나 겹치면 새로 매긴다. 겹친 채로 두면 블록 하나가 사라진다 */
function readParts(parts, dimension) {
  const ids = new Set();
  return parts.map((part) => {
    const { id } = part;
    const isUsable =
      typeof id === "string" && id.trim() && id.length <= 60 && !ids.has(id);
    const clean = {
      ...cleanPart(part),
      id: isUsable ? id : crypto.randomUUID(),
      locked: part.locked === true,
    };
    if (dimension === "2d") clean.position[2] = 0;
    ids.add(clean.id);
    return clean;
  });
}

const MAX_HOSTS = 10; // 서버의 GameAppService.MAX_ALLOWED_HOSTS
const MAX_HOST_LENGTH = 100; // 서버는 253자까지 받지만, 묻는 창의 글이 길면 브라우저가 뒷부분을 자를 수 있다

/**
 * 허용 도메인을 서버(GameAppService.cleanHosts)와 같은 규칙으로 정리한다.
 * 불러올지 묻는 창에 보여 준 주소와 저장되는 주소가 같아야 하므로, 다 보여 줄 수 없는 파일은 읽지 않는다
 */
function readHosts(raw) {
  const wrong = { error: "허용 도메인이 잘못된 파일입니다." };
  if (!Array.isArray(raw)) return wrong;
  const hosts = new Set();
  for (const value of raw) {
    if (typeof value !== "string") return wrong;
    const host = value
      .trim()
      .toLowerCase()
      .replace(/^https?:\/\//, "")
      .replace(/\/.*$/, "");
    if (!/^[a-z0-9-]+(\.[a-z0-9-]+)+$/.test(host)) return wrong;
    if (host.length > MAX_HOST_LENGTH)
      return {
        error: `허용 도메인은 ${MAX_HOST_LENGTH}자까지 불러올 수 있습니다.`,
      };
    hosts.add(host);
  }
  if (hosts.size > MAX_HOSTS)
    return { error: `허용 도메인은 ${MAX_HOSTS}개까지 등록할 수 있습니다.` };
  return { list: [...hosts] };
}

/**
 * 불러올지 물을 때 덧붙일 말. 허용 도메인은 파일을 만든 사람이 정하는데, 이 게임의 비밀키는 불러온 뒤에도 남아 있다.
 * 그래서 남이 준 스크립트가 비밀키를 자기 주소로 보낼 수 있다. 요청을 보낼 곳이 없는 파일이면 빈 글
 * @param allowedHosts readGame 이 정리한 주소. 줄이지 않고 모두 보여 준다
 */
export function hostWarning(allowedHosts) {
  if (!allowedHosts.length) return "";
  return (
    "\n주의: 이 파일의 스크립트는 이 게임에 등록된 비밀키를 아래 주소로 보낼 수 있습니다. 모르는 주소가 있으면 불러오지 마세요.\n" +
    allowedHosts.map((host) => `- ${host}\n`).join("")
  );
}

/** 게임 이름으로 만든 파일 이름. 윈도우에서 쓸 수 없는 글자는 _ 로 바꾼다 */
export const fileNameOf = (title) =>
  `${title.trim().replace(/[\\/:*?"<>|\p{Cc}]/gu, "_") || "game"}.json`;

/**
 * @param getContent 지금 화면의 편집 내용을 돌려주는 함수. 저장하지 않은 것도 내보낸다
 * @param load 파일 이름과 읽은 내용을 받아 편집 화면을 바꾸는 함수
 */
export function mountGameFile(getContent, load) {
  $("game-export").onclick = () => {
    const content = getContent();
    const url = URL.createObjectURL(
      new Blob([writeGame(content)], { type: "application/json" }),
    );
    const link = document.createElement("a");
    link.href = url;
    link.download = fileNameOf(content.title);
    link.click();
    // 바로 지우면 내려받기가 시작되기 전에 주소가 사라지는 브라우저가 있다
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
  };

  const input = $("game-file");
  $("game-import").onclick = () => input.click();
  input.onchange = async () => {
    const [file] = input.files;
    if (!file) return;
    const { content, error } =
      file.size > MAX_BYTES
        ? { error: "파일이 너무 큽니다." }
        : readGame(await file.text().catch(() => ""));
    input.value = ""; // 같은 파일을 고쳐서 다시 골라도 알아채게
    if (error) alert(`${file.name}을(를) 불러올 수 없습니다.\n${error}`);
    else load(file.name, content);
  };
}
