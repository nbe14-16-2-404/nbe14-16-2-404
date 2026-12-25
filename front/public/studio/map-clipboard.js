// 브라우저의 복사·붙여넣기를 맵의 블록에 잇는 부분. 클립보드에 담긴 값을 확인하는 일은 clipboard.js, 맵에 놓는 일은 editor.js 가 한다.
import { PARTS_TYPE, readParts } from "./clipboard.js";
import { isDialogOpen, isTextField } from "./shortcuts.js";

/**
 * @param canEditMap 지금 맵을 고쳐도 되는지 주는 함수
 * @param partsToCopy 복사할 블록들을 주는 함수
 * @param paste 붙여 넣을 블록들을 받아 맵에 놓는 함수
 */
export function mountMapClipboard({ canEditMap, partsToCopy, paste }) {
  /** 복사·붙여넣기가 맵의 블록에 대한 것인지. 입력칸이나 코드 편집기에 있거나 글자를 골랐으면 브라우저에 맡긴다 */
  function isClipboardForMap() {
    const el = document.activeElement;
    return (
      !["INPUT", "TEXTAREA", "SELECT"].includes(el.tagName) &&
      !isTextField(el) &&
      getSelection().isCollapsed &&
      !isDialogOpen() &&
      canEditMap()
    );
  }

  // 키가 아니라 브라우저의 복사·붙여넣기 이벤트를 쓴다. 권한을 묻지 않고 다른 탭과 주고받을 수 있고, 한글 입력 상태에서도 온다
  addEventListener("copy", (e) => {
    const parts = partsToCopy();
    if (!parts.length || !isClipboardForMap()) return;
    e.preventDefault();
    e.clipboardData.setData(PARTS_TYPE, JSON.stringify(parts));
  });

  // 코드 편집기는 붙여넣기를 직접 처리하므로 그보다 먼저(capture) 받는다
  addEventListener(
    "paste",
    (e) => {
      const parts = readParts(e.clipboardData.getData(PARTS_TYPE));
      if (!parts) return;
      // 입력칸이나 코드 편집기에서도 막는다. 붙일 글자가 없어서, 그냥 두면 골라 둔 글자만 지워진다
      e.preventDefault();
      e.stopPropagation();
      if (!isClipboardForMap()) return;
      paste(parts);
    },
    { capture: true },
  );
}
