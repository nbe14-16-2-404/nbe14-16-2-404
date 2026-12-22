// 코드 편집기: VS Code 의 편집기 부분인 Monaco 를 server.js 입력칸 자리에 띄운다.
//
// 원래 있던 <textarea> 는 숨기기만 하고 내용을 계속 맞춰 둔다. 그래서 저장 코드는 지금까지처럼 textarea 만 읽으면 되고,
// 파일은 scripts/copy-studio-libs.mjs 가 node_modules 에서 복사해 둔 것을 쓴다. Monaco 를 못 받아 오면(인터넷 끊김 등) textarea 가 그대로 남아 편집할 수 있다.
// 웹 워커 안에서도 쓰므로 전체 주소여야 한다
const BASE = new URL("./lib/monaco", import.meta.url).href;

let editor = null;
let textarea = null;
let fontSize = 14;

export function focusCode() {
  (editor || textarea || document.getElementById("script")).focus();
}

export function setCodeFontSize(px) {
  fontSize = px;
  editor?.updateOptions({ fontSize: px });
}

/** textarea 에 코드가 채워진 뒤에 부른다 */
export async function mountCodeEditor(target) {
  textarea = target;
  try {
    const [monaco, apiTypes] = await Promise.all([
      loadMonaco(),
      loadApiTypes(),
    ]);
    setupLanguage(monaco, apiTypes);
    create(monaco);
  } catch (e) {
    console.warn("코드 편집기를 불러오지 못해 기본 입력칸을 씁니다.", e);
  }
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

function setupLanguage(monaco, apiTypes) {
  const { javascriptDefaults: js, ScriptTarget } = monaco.languages.typescript;
  js.setCompilerOptions({
    target: ScriptTarget.ES2022,
    // 서버에서 도는 코드라 window, document 같은 브라우저 기능이 없다. 'dom' 을 빼서 쓰면 오류로 보이게 한다
    lib: ["es2022"],
    allowJs: true,
    checkJs: true, // 없는 함수 이름을 쓰면 밑줄로 알려준다
    allowNonTsExtensions: true,
  });
  js.setDiagnosticsOptions({
    // 타입이 안 맞는다는 경고는 끈다. JS 에서는 잘 도는 코드(객체에 값 덧붙이기 등)에도 떠서 헷갈린다.
    // 오타(2551 "혹시 이거?"), 없는 이름(2304), 문법 오류는 그대로 보여 준다.
    diagnosticCodesToIgnore: [2322, 2339, 2345, 2353, 2739, 2740, 2741],
    noSuggestionDiagnostics: true,
  });
  js.addExtraLib(apiTypes, "script-api.d.ts");
}

function create(monaco) {
  const host = document.createElement("div");
  host.id = "code-editor";
  textarea.before(host);
  textarea.hidden = true;

  editor = monaco.editor.create(host, {
    value: textarea.value,
    language: "javascript",
    theme: "vs-dark",
    fontSize,
    tabSize: 2,
    automaticLayout: true, // 칸 크기가 바뀌면 따라 바뀐다
    minimap: { enabled: false },
    scrollBeyondLastLine: false,
    fixedOverflowWidgets: true, // 칸이 낮아도 자동완성 목록이 잘리지 않게
  });
  editor.onDidChangeModelContent(() => {
    textarea.value = editor.getValue();
    textarea.dispatchEvent(new Event("input")); // "저장 안 됨" 표시
  });
}
