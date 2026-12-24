// 테스트 플레이에서 스크립트가 datastore 에 저장한 값. 공개 게임의 저장값은 플레이어의 기록이라 여기에 없다.
import * as api from "./api.js";

const $ = (id) => document.getElementById(id);

export function mountTestData() {
  $("test-data-refresh").onclick = refresh;
  $("test-data-clear").onclick = clear;
  // 테스트 플레이에서 뒤로 가기로 돌아오면 화면이 떠날 때 모습 그대로 되살아난다
  addEventListener("pageshow", (e) => {
    if (e.persisted) refresh();
  });
  refresh();
}

async function refresh() {
  const r = await api.getTestData();
  if (!r.error) return render(r.data);
  showCount(0);
  $("test-data-list").textContent = r.error.msg;
}

async function clear() {
  if (
    !confirm(
      "테스트 저장값을 모두 비울까요? 되돌릴 수 없습니다.\n" +
        "공개된 게임의 저장값은 바뀌지 않습니다.\n\n" +
        "테스트 플레이 창이 열려 있으면 스크립트가 값을 다시 저장할 수 있으니 먼저 닫아 주세요.",
    )
  )
    return;
  const r = await api.clearTestData();
  await refresh(); // 비웠는데 응답만 끊겼을 수 있어 실패해도 다시 읽는다
  if (!r.error) return;
  if (["500-0", "503-0"].includes(r.error.resultCode))
    alert(
      "비워졌는지 확인하지 못했습니다. 테스트 저장값 목록을 확인해 주세요.",
    );
  else alert("비우기 실패: " + r.error.msg);
}

function showCount(count) {
  $("test-data-title").textContent =
    "테스트 저장값" + (count ? ` (${count})` : "");
  $("test-data-clear").hidden = !count;
}

function render(entries) {
  showCount(entries.length);
  if (!entries.length) {
    $("test-data-list").innerHTML = '<li class="muted">저장된 값 없음</li>';
    return;
  }
  $("test-data-list").replaceChildren(
    ...entries.map(({ key, valueJson, length }) => {
      const li = document.createElement("li");
      const name = document.createElement("b");
      name.textContent = key;
      const value = document.createElement("code");
      value.textContent = valueJson;
      li.append(name, value);
      if (length > valueJson.length) {
        const cut = document.createElement("span");
        cut.className = "muted";
        cut.textContent = ` … (전체 ${length.toLocaleString("ko-KR")}자)`;
        li.append(cut);
      }
      return li;
    }),
  );
}
