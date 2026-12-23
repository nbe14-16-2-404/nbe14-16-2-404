// 공개 게임에서 난 스크립트 오류 목록. 테스트 플레이의 오류는 플레이 화면의 콘솔에 나오므로 여기에는 없다.
import * as api from "./api.js";

const $ = (id) => document.getElementById(id);

/** 발행한 게임일 때만 부른다. 발행 전에는 공개 방이 없어 오류가 날 수 없다 */
export function mountScriptErrors() {
  $("script-errors").hidden = false;
  $("script-errors-refresh").onclick = refresh;
  $("script-errors-clear").onclick = clear;
  refresh();
}

async function refresh() {
  const r = await api.getScriptErrors();
  if (r.error) $("script-error-list").textContent = r.error.msg;
  else render(r.data);
}

async function clear() {
  if (!confirm("오류 목록을 비울까요? 같은 오류가 다시 나면 또 보입니다."))
    return;
  const r = await api.clearScriptErrors();
  if (r.error) alert("비우기 실패: " + r.error.msg);
  else render([]);
}

function render(errors) {
  $("script-errors-title").textContent =
    "공개 게임 오류" + (errors.length ? ` (${errors.length})` : "");
  $("script-errors-title").classList.toggle("error", errors.length > 0);
  $("script-errors-clear").hidden = !errors.length;

  if (!errors.length) {
    $("script-error-list").innerHTML =
      '<li class="muted">기록된 오류 없음</li>';
    return;
  }
  $("script-error-list").replaceChildren(
    ...errors.map(({ version, message, count, lastAt }) => {
      const li = document.createElement("li");
      const text = document.createElement("code");
      text.textContent = message;
      const info = document.createElement("div");
      info.className = "muted";
      const time = new Date(lastAt).toLocaleString("ko-KR", {
        dateStyle: "short",
        timeStyle: "short",
      });
      info.textContent = `v${version} · ${count.toLocaleString("ko-KR")}번 · ${time}`;
      li.append(text, info);
      return li;
    }),
  );
}
