// 삭제 확인창. confirm() 도 prompt() 처럼 앱에 내장된 브라우저에서 안 될 수 있어 <dialog> 로 띄운다.

/**
 * @param {string} title 지울 게임 이름
 * @param {() => Promise<string|null>} onDelete 실제 삭제. 실패하면 보여 줄 이유를, 성공하면 null 을 돌려준다
 */
export function confirmDelete(title, onDelete) {
  const dialog = document.createElement('dialog');
  dialog.innerHTML = `
    <p><b></b> 게임을 삭제할까요?<br>맵과 스크립트가 지워지고 되돌릴 수 없습니다.</p>
    <p class="error"></p>
    <button class="btn" autofocus>취소</button>
    <button class="btn danger">삭제</button>`;
  dialog.querySelector('b').textContent = title;
  const [cancel, remove] = dialog.querySelectorAll('button');
  cancel.onclick = () => dialog.close();
  remove.onclick = async () => {
    remove.disabled = true;
    const error = await onDelete().catch(() => '서버에 연결하지 못했습니다.');
    if (!error) return dialog.close();
    dialog.querySelector('.error').textContent = error;
    remove.disabled = false;
  };
  dialog.onclose = () => dialog.remove();
  document.body.appendChild(dialog);
  dialog.showModal();
}
