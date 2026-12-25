// 코드 편집기: VS Code 의 편집기 부분인 Monaco 를 스크립트 입력칸 자리에 띄운다.
//
// 원래 있던 <textarea> 는 숨기기만 하고 내용을 계속 맞춰 둔다. 그래서 저장 코드는 지금까지처럼 textarea 만 읽으면 되고,
// 파일은 scripts/copy-studio-libs.mjs 가 node_modules 에서 복사해 둔 것을 쓴다. Monaco 를 못 받아 오면(인터넷 끊김 등) textarea 가 그대로 남아 편집할 수 있다.
// 웹 워커 안에서도 쓰므로 전체 주소여야 한다
const BASE = new URL("./lib/monaco", import.meta.url).href;

let editor = null;
let textarea = null;
let fontSize = 14;
let monaco = null;
let file = null; // 지금 열려 있는 파일. script-files.js 가 정한다
const opened = new Map(); // 파일 id → { model, viewState }. 파일마다 되돌리기 기록과 커서 위치가 따로다

export function focusCode() {
  (editor || textarea || document.getElementById("script")).focus();
}

/**
 * 줄 번호를 코드에서 몇 번째 글자인지로 바꾼다. 줄이 모자라면 마지막 줄로 한다.
 * @param index 그 줄에서 몇 번째 글자인지(0부터). 안 주면 들여쓰기 다음 글자
 * @returns { offset, found } found 는 그 줄이 있었는지
 */
export function lineToOffset(code, line, index) {
  const lines = code.split("\n");
  const target = Math.min(line, lines.length);
  const before = lines
    .slice(0, target - 1)
    .reduce((n, l) => n + l.length + 1, 0);
  const indent = Math.max(lines[target - 1].search(/\S/), 0);
  return { offset: before + (index ?? indent), found: target === line };
}

/** 몇 번째 글자인지를 Monaco 의 줄과 칸(1부터)으로 바꾼다 */
export function offsetToPosition(code, offset) {
  const lines = code.slice(0, offset).split("\n");
  return { lineNumber: lines.length, column: lines.at(-1).length + 1 };
}

/**
 * 지금 열린 파일의 그 줄로 커서를 옮긴다. 줄이 모자라면 마지막 줄로 간다.
 * @param {{ index: number, length: number }} [match] 그 줄에서 선택할 글자들
 * @returns 그 줄이 있었는지
 */
export function goToLine(line, match) {
  const input = textarea || document.getElementById("script");
  const { offset, found } = lineToOffset(input.value, line, match?.index);
  const end = offset + (match?.length ?? 0);
  const position = offsetToPosition(input.value, offset);
  if (editor) {
    const endPosition = offsetToPosition(input.value, end);
    const range = monaco.Range.fromPositions(position, endPosition);
    editor.setSelection(range);
    editor.revealRangeInCenter(range); // 긴 줄이면 옆으로도 스크롤한다
  } else {
    input.setSelectionRange(offset, end);
    // 입력칸은 커서가 있는 곳으로 저절로 스크롤되지 않는다
    const lineHeight = input.scrollHeight / input.value.split("\n").length;
    input.scrollTop =
      lineHeight * (position.lineNumber - 1) - input.clientHeight / 2;
    input.scrollLeft = match ? scrollLeftFor(input, offset, end) : 0;
  }
  return found;
}

/** 입력칸에서 start~end 글자가 보이는 가로 스크롤 위치. 맨 왼쪽에서도 보이면 0 */
function scrollLeftFor(input, start, end) {
  const style = getComputedStyle(input);
  const context = document.createElement("canvas").getContext("2d");
  context.font = style.font; // 한글은 영문보다 넓어서 글자 수로는 계산할 수 없다
  const lineStart = input.value.lastIndexOf("\n", start - 1) + 1;
  const widthTo = (offset) => {
    const text = input.value.slice(lineStart, offset);
    return context.measureText(
      text.replaceAll("\t", " ".repeat(Number(style.tabSize))),
    ).width;
  };
  return widthTo(end) < input.clientWidth - 20 // 안쪽 여백
    ? 0
    : widthTo(start) - input.clientWidth / 2;
}

export function setCodeFontSize(px) {
  fontSize = px;
  editor?.updateOptions({ fontSize: px });
}

/** 다른 파일을 연다. Monaco 가 아직 안 떴으면 입력칸에만 채우고, 뜬 뒤에 이 파일부터 보여 준다 */
export function showFile(next) {
  const before = opened.get(file?.id);
  if (before) before.viewState = editor.saveViewState();
  file = next;
  const input = textarea || document.getElementById("script");
  input.value = next.code;
  input.setSelectionRange(0, 0); // 값을 넣으면 커서가 맨 끝으로 간다
  if (editor) showInEditor();
}

/** 지운 파일의 편집 기록을 버린다. 다른 파일을 연 뒤에 부른다 */
export function closeFile({ id }) {
  opened.get(id)?.model.dispose();
  opened.delete(id);
}

function showInEditor() {
  if (!opened.has(file.id)) {
    // 파일마다 폴더를 따로 두고 모듈 이름에 못 쓰는 ~ 를 쓴다. require('./이름')이 다른 파일의 이 주소와 맞으면 엉뚱한 밑줄이 쳐진다
    const uri = monaco.Uri.parse(`file:///${file.id}/~.js`);
    const model = monaco.editor.createModel(file.code, "javascript", uri);
    model.updateOptions({ tabSize: 2 });
    opened.set(file.id, { model, viewState: null });
  }
  const { model, viewState } = opened.get(file.id);
  setDiagnostics();
  editor.setModel(model);
  editor.restoreViewState(viewState);
}

/** showFile 로 처음 파일을 정한 뒤에 부른다 */
export async function mountCodeEditor(target) {
  textarea = target;
  textarea.addEventListener("keydown", indentWithTab);
  try {
    const [loaded, apiTypes] = await Promise.all([
      loadMonaco(),
      loadApiTypes(),
    ]);
    monaco = loaded;
    addEventListener("unhandledrejection", ignoreCanceled);
    setupLanguage(apiTypes);
    create();
  } catch (e) {
    console.warn("코드 편집기를 불러오지 못해 기본 입력칸을 씁니다.", e);
  }
}

/**
 * 커서가 있는 단어를 강조하려고 기다리던 중에 파일을 바꾸면 Monaco 가 그 작업을 취소하는데, 취소를 받아 주는 곳이 없어 콘솔에
 * 오류로 남는다. 취소는 잘못된 것이 아니므로 그것만 막고, 다른 오류는 그대로 둔다.
 */
export function ignoreCanceled(event) {
  // Monaco 의 CancellationError 는 이름과 내용이 모두 "Canceled" 다
  const { name, message } = event.reason ?? {};
  if (name === "Canceled" && message === "Canceled") event.preventDefault();
}

/** 기본 입력칸(Monaco 를 못 불러왔을 때): Tab 은 들여쓰기 */
function indentWithTab(e) {
  if (e.key !== "Tab") return;
  e.preventDefault();
  const ta = e.target;
  const s = ta.selectionStart;
  ta.setRangeText("  ", s, ta.selectionEnd, "end");
  ta.dispatchEvent(new Event("input"));
}

async function loadApiTypes() {
  const res = await fetch("./script-api.d.ts");
  if (!res.ok) throw new Error("script-api.d.ts " + res.status);
  return res.text();
}

function loadMonaco() {
  // 워커는 baseUrl 을 먼저 알아야 나머지 파일을 찾는다. 그래서 baseUrl 을 정하고 파일을 불러오는 짧은 코드로 감싼다
  const worker = URL.createObjectURL(
    new Blob(
      [
        `self.MonacoEnvironment = { baseUrl: '${BASE}/' }; importScripts('${BASE}/vs/base/worker/workerMain.js');`,
      ],
      { type: "text/javascript" },
    ),
  );
  window.MonacoEnvironment = { getWorkerUrl: () => worker };

  return new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = `${BASE}/vs/loader.js`;
    script.onerror = () => reject(new Error("Monaco 다운로드 실패"));
    script.onload = () => {
      window.require.config({ paths: { vs: `${BASE}/vs` } });
      window.require(
        ["vs/editor/editor.main"],
        () => resolve(window.monaco),
        reject,
      );
    };
    document.head.appendChild(script);
  });
}

function setupLanguage(apiTypes) {
  const { javascriptDefaults: js, ScriptTarget } = monaco.languages.typescript;
  js.setCompilerOptions({
    target: ScriptTarget.ES2022,
    // 서버에서 도는 코드라 window, document 같은 브라우저 기능이 없다. 'dom' 을 빼서 쓰면 오류로 보이게 한다
    lib: ["es2022"],
    allowJs: true,
    checkJs: true, // 없는 함수 이름을 쓰면 밑줄로 알려준다
    allowNonTsExtensions: true,
    moduleDetection: 3, // force: 파일마다 변수가 따로다. 이게 없으면 두 파일의 같은 변수 이름에 밑줄이 쳐진다
  });
  js.addExtraLib(apiTypes, "script-api.d.ts");
}

function setDiagnostics() {
  const { javascriptDefaults: js } = monaco.languages.typescript;
  js.setDiagnosticsOptions({
    // 타입이 안 맞는다는 경고는 끈다. JS 에서는 잘 도는 코드(객체에 값 덧붙이기 등)에도 떠서 헷갈린다.
    // 오타(2551 "혹시 이거?"), 없는 이름(2304), 문법 오류는 그대로 보여 준다.
    // 2307: require('이름')을 npm 모듈로 알고 못 찾았다고 한다. 1108: 모듈은 맨 바깥에서 return 할 수 있다(server.js 는 안 된다).
    diagnosticCodesToIgnore: [
      2322,
      2339,
      2345,
      2353,
      2739,
      2740,
      2741,
      2307,
      ...(file.isModule ? [1108] : []),
    ],
    noSuggestionDiagnostics: true,
  });
}

function create() {
  const host = document.createElement("div");
  host.id = "code-editor";
  textarea.before(host);
  // 편집기가 뜨기 전에 입력칸에서 치고 있었으면 같은 자리에서 이어서 칠 수 있게 한다. 숨기면 포커스가 사라지므로 먼저 읽는다
  const wasTyping = document.activeElement === textarea;
  const start = offsetToPosition(textarea.value, textarea.selectionStart);
  const end = offsetToPosition(textarea.value, textarea.selectionEnd);
  textarea.hidden = true;

  editor = monaco.editor.create(host, {
    model: null,
    theme: "vs-dark",
    fontSize,
    automaticLayout: true, // 칸 크기가 바뀌면 따라 바뀐다
    minimap: { enabled: false },
    scrollBeyondLastLine: false,
    fixedOverflowWidgets: true, // 칸이 낮아도 자동완성 목록이 잘리지 않게
  });
  showInEditor();
  editor.setSelection({
    startLineNumber: start.lineNumber,
    startColumn: start.column,
    endLineNumber: end.lineNumber,
    endColumn: end.column,
  });
  editor.revealLineInCenterIfOutsideViewport(end.lineNumber);
  if (wasTyping) focusCode();
  editor.onDidChangeModelContent(() => {
    textarea.value = editor.getValue();
    textarea.dispatchEvent(new Event("input")); // "저장 안 됨" 표시
  });
}
