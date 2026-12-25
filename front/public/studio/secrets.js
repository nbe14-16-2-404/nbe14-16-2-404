// 스크립트가 http.secret() 으로 쓰는 비밀키. 맵과 달리 "저장"을 기다리지 않고 바로 서버에 저장된다. 값은 다시 볼 수 없다.
import * as api from "./api.js";

const $ = (id) => document.getElementById(id);

/** @param onSaved 비밀키를 저장했을 때 부르는 함수 */
export function mountSecrets(onSaved) {
  api.getSecrets().then((r) => {
    if (r.error) $("secret-list").textContent = r.error.msg;
    else renderSecrets(r.data);
  });

  $("secret-form").onsubmit = async (e) => {
    e.preventDefault();
    const f = e.target;
    const r = await api.putSecret(
      f.secretName.value.trim(),
      f.secretValue.value,
    );
    if (r.error) {
      alert("저장 실패: " + r.error.msg);
      return;
    }
    f.secretValue.value = "";
    renderSecrets(r.data);
    onSaved();
  };
}

function renderSecrets(secrets) {
  const ul = $("secret-list");
  ul.replaceChildren();
  if (!secrets.length)
    ul.innerHTML = '<li class="muted small">등록된 비밀키 없음</li>';
  for (const { name, usable } of secrets) {
    const li = document.createElement("li");
    li.innerHTML = `<code></code> <span class="small"></span> <button class="btn small" type="button">삭제</button>`;
    li.querySelector("code").textContent = name;
    const state = li.querySelector("span");
    // 서버에 암호화 키가 없을 때도 usable이 false다. 그때는 다시 저장해도 막히므로 단정하지 않는다
    state.textContent = usable
      ? "설정됨"
      : "사용할 수 없음: 값을 다시 저장해 보세요";
    state.classList.add(usable ? "muted" : "error");
    li.querySelector("button").onclick = async () => {
      if (!confirm(`비밀키 ${name} 을(를) 삭제할까요?`)) return;
      const r = await api.deleteSecret(name);
      if (r.error) alert("삭제 실패: " + r.error.msg);
      else renderSecrets(r.data);
    };
    ul.appendChild(li);
  }
}
