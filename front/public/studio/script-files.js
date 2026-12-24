// 게임의 스크립트 파일들: 늘 있는 server.js 하나 + require('이름')으로 불러다 쓰는 모듈 여러 개.
// 목록을 화면에 보여 주고, 고른 파일의 코드를 코드 편집기에 연다. 저장은 editor.js 가 getScripts() 로 읽어서 한다.
import { closeFile, focusCode, goToLine, showFile } from "./code-editor.js";
import { parseErrorLocation, readLocationParams } from "./error-location.js";

const $ = (id) => document.getElementById(id);

let server = { id: "server", name: "server", code: "", isModule: false };
let modules = []; // { id, name, code, isModule }. id 는 이 화면에서만 쓴다. 이름을 바꿔도 편집기의 되돌리기 기록이 이어진다
let current = server;
let nextId = 1;
let onChange = () => {};
let onFilesChange = () => {};

const NAME = /^[\p{L}\p{N}_-]{1,40}$/u;

/**
 * 모듈 이름을 쓸 수 있는지. 서버(ScriptModule, GameAppService)와 같은 규칙이다.
 * @param {string[]} others 다른 모듈들의 이름
 * @returns 쓸 수 없는 이유. 쓸 수 있으면 null
 */
export function checkModuleName(name, others) {
  if (!NAME.test(name))
    return "이름은 글자, 숫자, _, - 로 40자까지 쓸 수 있습니다.";
  const lower = name.toLowerCase();
  if (lower === "server" || lower === "runtime")
    return `${name} 은(는) 쓸 수 없는 이름입니다.`;
  if (others.some((other) => other.toLowerCase() === lower))
    return "같은 이름의 모듈이 있습니다.";
  return null;
}

/** 오류 메시지를 "위치 버튼 + 내용"으로 그린다. 버튼을 누르면 그 파일의 그 줄을 연다 */
export function renderScriptError(element, message) {
  const { text, name, line } = parseErrorLocation(message);
  element.replaceChildren(text);
  if (!name) return;
  const button = document.createElement("button");
  button.type = "button";
  button.className = "error-location";
  button.textContent = `${name}.js${line ? ":" + line : ""}`;
  button.title = "코드에서 보기";
  button.onclick = () => openAt(name, line);
  element.prepend(button, " ");
}

/**
 * 그 파일의 그 줄을 연다. 오류나 검색 결과가 나온 뒤에 코드가 바뀌어 없으면 알려 준다.
 * @param {{ index: number, length: number }} [match] 그 줄에서 선택할 글자들
 */
export function openAt(name, line, match) {
  // 모듈 이름은 server 일 수 없어 겹치지 않는다
  const file = files().find((f) => f.name === name);
  if (!file) {
    alert(
      `${name}.js 가 지금 코드에 없습니다. 지웠거나 이름을 바꿨을 수 있습니다.`,
    );
    return;
  }
  open(file);
  const found = !line || goToLine(line, match);
  focusCode();
  if (!found)
    alert(
      `${name}.js 에 ${line}번째 줄이 없습니다. 그 사이에 코드가 바뀌었습니다.`,
    );
}

/**
 * 플레이 화면의 콘솔에서 오류 위치를 누르고 왔으면(editor.html?game=3&file=shop&line=12) 그 파일의 그 줄을 연다.
 * 화면을 다 그린 뒤에 부른다. 그 사이 코드가 바뀌어 파일이나 줄이 없으면 알림창이 떠서, 닫을 때까지 나머지가 멈춘다.
 */
export function openFromAddress() {
  const target = readLocationParams(location.search);
  // 새로고침할 때마다 다시 그 줄로 가지 않게 주소에서 지운다
  const url = new URL(location.href);
  url.searchParams.delete("file");
  url.searchParams.delete("line");
  history.replaceState(history.state, "", url);

  if (target) openAt(target.name, target.line);
}

/** @param change 코드나 모듈 목록이 바뀔 때마다 부를 함수 */
export function openScripts(place, change) {
  onChange = change;
  readFiles(place);
  open(server);

  // 코드 편집기도 고칠 때마다 이 입력칸에 옮겨 적고 input 을 알린다
  $("script").addEventListener("input", () => {
    current.code = $("script").value;
    onChange();
  });
  $("script-file").onchange = (e) => {
    open(files().find((file) => file.id === e.target.value));
    focusCode();
  };
  $("module-add").onclick = add;
  $("module-rename").onclick = rename;
  $("module-delete").onclick = remove;
}

/** 모든 파일을 다른 버전의 것으로 바꾼다. 코드 편집기의 되돌리기로 두 버전이 섞이지 않게 기록도 새로 시작한다 */
export function replaceScripts(place) {
  const old = files();
  readFiles(place);
  open(server);
  for (const file of old) closeFile(file);
}

function readFiles(place) {
  server = { ...server, id: "server" + nextId++, code: place.script || "" };
  modules = (place.modules || []).map((m) => newModule(m.name, m.code));
  onFilesChange();
}

export function getScripts() {
  return {
    script: server.code,
    modules: modules.map(({ name, code }) => ({ name, code })),
  };
}

/** @param listener 파일이 생기거나 없어지거나 이름이 바뀔 때, 모든 파일을 새로 읽었을 때 부를 함수 */
export function watchFiles(listener) {
  onFilesChange = listener;
}

const files = () => [server, ...modules];

const newModule = (name, code) => ({
  id: "module" + nextId++,
  name,
  code,
  isModule: true,
});

function open(file) {
  current = file;
  showFile(file);
  render();
}

function render() {
  $("script-tree").replaceChildren(
    ...files().map((file) => {
      const li = document.createElement("li");
      li.className = "tree-item script" + (file === current ? " selected" : "");
      li.textContent = `${file.isModule ? "📦" : "📜"} ${file.name}.js`;
      li.onclick = () => {
        open(file);
        focusCode();
      };
      return li;
    }),
  );
  $("script-file").replaceChildren(
    ...files().map((file) => new Option(file.name + ".js", file.id)),
  );
  $("script-file").value = current.id;
  $("script-kind").textContent = current.isModule
    ? `require('${current.name}')로 불러옵니다`
    : "서버에서 실행";
  $("module-rename").hidden = $("module-delete").hidden = !current.isModule;
}

/** 쓸 수 있는 이름을 받을 때까지 묻는다. @returns 이름. 취소하면 null */
function askName(message, initial, others) {
  let name = initial;
  let problem = "";
  for (;;) {
    name = prompt(problem ? `${problem}\n${message}` : message, name);
    if (name === null) return null;
    name = name.trim().replace(/\.js$/, "").normalize("NFC");
    problem = checkModuleName(name, others);
    if (!problem) return name;
  }
}

function add() {
  const names = modules.map((m) => m.name);
  let n = 1;
  while (checkModuleName("module" + n, names)) n++;
  const name = askName("새 모듈의 이름", "module" + n, names);
  if (name === null) return;
  const added = newModule(
    name,
    `// 다른 스크립트에서 const ${/^[\p{L}_][\p{L}\p{N}_]*$/u.test(name) ? name : "m"} = require('${name}'); 로 불러옵니다.\n` +
      "function hello(player) {\n  player.message('안녕하세요!');\n}\n\n" +
      "return { hello };\n",
  );
  modules.push(added);
  open(added);
  onChange();
  onFilesChange();
  focusCode();
}

function rename() {
  const name = askName(
    "모듈의 새 이름. 다른 스크립트의 require 는 직접 고쳐야 합니다.",
    current.name,
    modules.filter((m) => m !== current).map((m) => m.name),
  );
  if (name === null || name === current.name) return;
  current.name = name;
  render();
  onChange();
  onFilesChange();
}

function remove() {
  if (
    !confirm(
      `모듈 ${current.name}.js 를 지울까요? 되돌리기로 살릴 수 없습니다.\n` +
        "잘못 지웠으면 저장하지 말고 새로고침한 뒤 편집을 버리세요.",
    )
  )
    return;
  const removed = current;
  modules = modules.filter((m) => m !== removed);
  open(server);
  closeFile(removed);
  onChange();
  onFilesChange();
  focusCode();
}
