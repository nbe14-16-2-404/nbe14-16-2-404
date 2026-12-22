// 닉네임 입력창. 브라우저 기본 prompt() 는 앱에 내장된 브라우저 등에서 지원되지 않아 <dialog> 로 직접 띄운다.

/** @returns {Promise<string|null>} 입력한 닉네임. 비웠거나 Esc 로 닫으면 null */
export function askNickname(initial = '') {
  return new Promise((resolve) => {
    const dialog = document.createElement('dialog');
    dialog.innerHTML = `
      <form method="dialog">
        <p><label for="nickname-input">닉네임을 입력하세요</label></p>
        <input id="nickname-input" maxlength="16" autocomplete="off">
        <button class="btn primary">확인</button>
      </form>`;
    const input = dialog.querySelector('input');
    input.value = initial;
    let submitted = false;
    dialog.querySelector('form').onsubmit = () => { submitted = true; };
    dialog.onclose = () => {
      dialog.remove();
      resolve(submitted ? input.value.trim() || null : null);
    };
    document.body.appendChild(dialog);
    dialog.showModal();
    input.select();
  });
}
