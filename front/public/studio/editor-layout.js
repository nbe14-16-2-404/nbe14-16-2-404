// 에디터 화면 배치: 코드·맵 크게 보기, 코드 칸 높이·글자 크기, API 도움말 여닫기.
// 게임 데이터는 건드리지 않는다. 고른 값은 이 브라우저(localStorage)에만 기억한다.
import { focusCode, setCodeFontSize } from "./code-editor.js";
import { mountScriptSearch } from "./script-search.js";

const $ = (id) => document.getElementById(id);
const body = document.body;

const KEY = "studioEditorLayout";
const layout = { height: Math.round(innerHeight * 0.4), font: 14, help: false };
try {
  Object.assign(layout, JSON.parse(localStorage.getItem(KEY)));
} catch {
  /* 저장된 값이 깨졌으면 기본값을 쓴다 */
}

function apply() {
  // 창을 줄여도 맵과 코드가 모두 조금은 보이게 한다
  const height = Math.max(120, Math.min(layout.height, innerHeight - 200));
  body.style.setProperty("--script-height", height + "px");
  body.style.setProperty("--script-font", layout.font + "px");
  setCodeFontSize(layout.font);
  $("cheatsheet").hidden = !layout.help;
  $("help-toggle").classList.toggle("on", layout.help);
}

function change(values) {
  Object.assign(layout, values);
  localStorage.setItem(KEY, JSON.stringify(layout));
  apply();
}

/** @param {'script'|'view'|null} target 크게 볼 곳. null 이면 원래 배치 */
function maximize(target) {
  body.classList.toggle("max-script", target === "script");
  body.classList.toggle("max-view", target === "view");
  $("script-max").textContent =
    target === "script" ? "✕ 원래대로 (Esc)" : "⛶ 코드 크게 보기";
  $("view-max").textContent =
    target === "view" ? "✕ 원래대로 (Esc)" : "⛶ 맵 크게 보기";
  if (target === "script") focusCode();
}

$("script-max").onclick = () =>
  maximize(body.classList.contains("max-script") ? null : "script");
$("view-max").onclick = () =>
  maximize(body.classList.contains("max-view") ? null : "view");
$("help-toggle").onclick = () => {
  closeSearch();
  change({ help: !layout.help });
};
$("font-down").onclick = () => change({ font: Math.max(11, layout.font - 1) });
$("font-up").onclick = () => change({ font: Math.min(24, layout.font + 1) });
addEventListener("keydown", (e) => {
  if (e.key === "Escape") maximize(null);
});
addEventListener("resize", apply);
// 도움말과 찾기를 함께 열면 좁은 창에서 코드가 보이지 않아, 하나를 열면 다른 하나를 닫는다
const closeSearch = mountScriptSearch(() => {
  if (body.classList.contains("max-view")) maximize(null);
  if (layout.help) change({ help: false });
});

// 코드 칸 위쪽 경계를 끌어 높이를 바꾼다
const handle = $("script-resize");
handle.onpointerdown = (e) => {
  e.preventDefault();
  handle.setPointerCapture(e.pointerId);
  handle.onpointermove = (move) =>
    change({ height: Math.round(innerHeight - move.clientY) });
};
handle.onpointerup = handle.onpointercancel = () => {
  handle.onpointermove = null;
};

apply();
