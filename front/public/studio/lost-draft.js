// 앞서 저장하지 못하고 닫힌 편집을 되살릴지 묻는 창. 보관하고 찾는 일은 draft-backup.js 가 한다.

const $ = (id) => document.getElementById(id);

/**
 * 앞서 저장하지 못하고 닫힌 편집이 있으면 되살릴지 묻는다
 * @param backup DraftBackup
 * @param saver DraftSaver
 * @param isDirty 이 화면에서 벌써 고치기 시작했는지 주는 함수
 * @param restore 되살리기로 한 편집을 받는 함수
 */
export async function askLostDraft({ backup, saver, isDirty, restore }) {
  const lost = await backup.findLost();
  if (!lost || isDirty()) return; // 묻기 전에 벌써 고치기 시작했으면 다음에 열 때 묻는다
  const dialog = $("lost-draft");
  $("lost-draft-time").textContent = new Date(lost.at).toLocaleString("ko-KR", {
    dateStyle: "short",
    timeStyle: "short",
  });
  $("lost-draft-older").hidden = !lost.olderCount;
  $("lost-draft-older-count").textContent = lost.olderCount;
  $("lost-draft-conflict").hidden = lost.baseSavedAt === saver.savedAt;
  // Esc 로 닫으면 되살릴지 버릴지 알 수 없다. 둘 중 하나를 고르게 한다
  dialog.oncancel = (e) => e.preventDefault();
  dialog.onclose = () => dialog.showModal();
  const close = () => {
    dialog.onclose = null;
    dialog.close();
  };
  $("lost-draft-restore").onclick = () => {
    close();
    restore(lost);
  };
  $("lost-draft-discard").onclick = () => {
    close();
    backup.discard(lost);
  };
  dialog.showModal();
}
