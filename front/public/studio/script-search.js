// 모든 스크립트 파일에서 찾기. 파일 하나 안에서 찾는 Ctrl+F 는 코드 편집기(Monaco)의 것을 그대로 쓴다.
// 저장된 초안이 아니라 지금 화면의 코드에서 찾는다.
import { focusCode } from "./code-editor.js";
import { getScripts, openAt, watchFiles } from "./script-files.js";

const $ = (id) => document.getElementById(id);

const MAX_RESULTS = 200; // 한 글자만 쳐도 수만 줄이 걸릴 수 있다. 다 그리면 화면이 멈춘다
const MAX_BEFORE = 30;
const MAX_TEXT = 200;
const REFRESH_DELAY = 200; // 치는 동안에는 기다린다 (밀리초)

/**
 * 대소문자를 가리지 않고 찾는다. 한 줄에 여러 번 나와도 결과는 하나다.
 * @param {{ name: string, code: string }[]} files
 * @returns { results, more } results 는 { name, line, index, before, match, after } 의 배열이고 index 는 줄에서 찾은 위치(0부터), more 는 limit 를 넘어 뺀 것이 있는지
 */
export function searchFiles(files, query, limit = MAX_RESULTS) {
  const results = [];
  if (!query) return { results, more: false };
  // 소문자로 바꿔서 찾으면 글자 수가 달라지는 글자(İ)가 있어 위치가 어긋난다. 그래서 기호를 글자 그대로 찾는 정규식을 쓴다
  const pattern = new RegExp(
    query.replace(/[\\^$.*+?()[\]{}|/]/g, "\\$&"),
    "iu",
  );
  for (const { name, code } of files) {
    // 편집기는 \r 도 줄바꿈으로 센다. 다르게 나누면 줄 번호가 어긋난다
    for (const [i, text] of code.split(/\r\n|\r|\n/).entries()) {
      const found = pattern.exec(text);
      if (!found) continue;
      if (results.length === limit) return { results, more: true };
      const { index } = found;
      results.push({ name, line: i + 1, index, ...cutAround(text, found) });
    }
  }
  return { results, more: false };
}

/** 들여쓰기를 빼고, 줄이 길면 찾은 곳 둘레만 남긴다 */
function cutAround(text, { index, 0: match }) {
  const indent = Math.min(text.search(/\S|$/), index);
  const start = Math.max(indent, index - MAX_BEFORE);
  const end = index + match.length;
  const last = Math.max(end, start + MAX_TEXT);
  return {
    before: (start > indent ? "…" : "") + text.slice(start, index),
    match,
    after: text.slice(end, last).trimEnd() + (text.length > last ? "…" : ""),
  };
}

/**
 * @param beforeOpen 패널을 열기 직전에 부를 함수. 코드 칸이 보이게 자리를 마련한다
 * @returns 패널을 닫는 함수
 */
export function mountScriptSearch(beforeOpen) {
  const panel = $("script-search");
  const input = $("script-search-text");

  const show = (open) => {
    panel.hidden = !open;
    $("search-toggle").classList.toggle("on", open);
  };
  const toggle = (open) => {
    if (open) beforeOpen();
    show(open);
    if (!open) return focusCode();
    input.focus();
    input.select();
  };

  $("search-toggle").onclick = () => toggle(panel.hidden);
  const refresh = () => {
    if (!panel.hidden) render(input.value);
  };
  input.oninput = input.onfocus = refresh;
  // 결과를 하나씩 눌러 고치다 줄이 늘거나 줄면 나머지 결과의 줄 번호가 어긋난다. 그래서 코드가 바뀌면 다시 찾는다
  let timer;
  $("script").addEventListener("input", () => {
    clearTimeout(timer);
    timer = setTimeout(refresh, REFRESH_DELAY);
  });
  // 모듈을 지우거나 이전 버전을 불러오면 옛 결과가 남지 않게 바로 다시 찾는다
  watchFiles(refresh);
  panel.addEventListener("keydown", (e) => {
    if (e.key !== "Escape") return;
    e.stopPropagation(); // 크게 보기까지 함께 풀리지 않게 한다
    if (!e.isComposing) toggle(false); // 한글을 조합하는 중의 Esc 는 입력기의 것이다
  });
  // 코드 편집기가 단축키를 먼저 가져가지 않게 capture 로 받는다
  addEventListener(
    "keydown",
    (e) => {
      if (!isSearchKey(e)) return;
      e.preventDefault();
      e.stopPropagation();
      toggle(true);
    },
    true,
  );
  return () => show(false);
}

function isSearchKey(e) {
  if (!(e.ctrlKey || e.metaKey) || !e.shiftKey || e.altKey) return false;
  // 한글 자판에서는 key 가 "ㄹ" 로 온다
  return /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase() === "f"
    : e.code === "KeyF";
}

function render(query) {
  const { script, modules } = getScripts();
  const { results, more } = searchFiles(
    [{ name: "server", code: script }, ...modules],
    query,
  );
  $("script-search-info").textContent = !query
    ? "대소문자를 가리지 않습니다"
    : more
      ? `${results.length}줄까지만 보입니다. 더 있으니 자세히 써 보세요`
      : results.length
        ? `${results.length}줄 찾음`
        : "찾은 곳 없음";
  $("script-search-list").replaceChildren(...results.map(resultItem));
}

function resultItem({ name, line, index, before, match, after }) {
  const button = document.createElement("button");
  button.type = "button";
  button.onclick = () => openAt(name, line, { index, length: match.length });
  const place = document.createElement("b");
  place.textContent = `${name}.js:${line}`;
  const code = document.createElement("code");
  const mark = document.createElement("mark");
  mark.textContent = match;
  code.append(before, mark, after);
  button.append(place, code);
  const li = document.createElement("li");
  li.append(button);
  return li;
}
