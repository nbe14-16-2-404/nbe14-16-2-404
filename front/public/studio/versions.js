// 발행한 버전 목록. 고른 버전을 편집 화면으로 불러온다. 불러오기만 해서는 서버의 초안도 공개된 게임도 바뀌지 않는다.
import * as api from "./api.js";

const $ = (id) => document.getElementById(id);

/**
 * 발행한 게임일 때만 부른다. 새로 발행하면 다시 부른다.
 * @param current 마지막으로 발행한 버전
 * @param load 불러온 버전 번호와 내용을 받아 편집 화면을 바꾸는 함수
 */
export async function mountVersions(current, load) {
  $("versions").hidden = false;
  $("version-load").onclick = () => loadSelected(load);
  const r = await api.getVersions();
  $("versions-error").textContent = r.error ? r.error.msg : "";
  $("version-load").disabled = !!r.error;
  if (r.error) return;
  $("version-list").replaceChildren(
    ...r.data.map(({ version, title, publishedAt }) => {
      const time = new Date(publishedAt).toLocaleString("ko-KR", {
        dateStyle: "short",
        timeStyle: "short",
      });
      const label = `v${version}${version === current ? " (최신)" : ""} · ${time} · ${title}`;
      return new Option(label, version);
    }),
  );
}

async function loadSelected(load) {
  const version = Number($("version-list").value);
  $("version-load").disabled = true;
  const r = await api.getVersion(version);
  $("version-load").disabled = false;
  if (r.error) alert("불러오기 실패: " + r.error.msg);
  else load(version, r.data);
}
