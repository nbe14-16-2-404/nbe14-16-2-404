// 키를 눌렀을 때 어떤 단축키인지, 그 키를 맵이 받아도 되는지 가리는 부분. 맵을 바꾸는 일은 editor.js 가 한다.

/**
 * 글자를 치는 칸인지. 여기서는 브라우저나 코드 편집기의 글자 되돌리기를 그대로 둔다.
 * 숫자 칸은 뺀다. 화살표 키로 바꾼 값은 브라우저가 되돌려 주지 않아서 맵 되돌리기를 쓴다.
 * 상품 가격은 맵과 상관없는 숫자 칸이라 넣는다. 빼면 가격을 되돌리려다 맵이 되돌아간다
 */
export function isTextField(el) {
  return (
    el.tagName === "TEXTAREA" ||
    (el.tagName === "INPUT" &&
      !["checkbox", "color", "number"].includes(el.type)) ||
    !!el.closest(".script-body, .product-form input")
  );
}

/** 맵 되돌리기 단축키면 "undo" 나 "redo", 아니면 null. 한글 입력 상태에서는 key 가 'ㅋ' 일 수 있어 자판 위치로도 본다 */
export function historyShortcut(e) {
  if (!(e.ctrlKey || e.metaKey) || e.altKey) return null;
  const key = /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase()
    : { KeyZ: "z", KeyY: "y" }[e.code];
  if (key === "z") return e.shiftKey ? "redo" : "undo";
  return key === "y" && e.ctrlKey ? "redo" : null;
}

export function isSelectAll(e) {
  if (!(e.ctrlKey || e.metaKey) || e.shiftKey || e.altKey) return false;
  return /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase() === "a"
    : e.code === "KeyA";
}

/** Ctrl+F 같은 브라우저의 단축키는 건드리지 않는다 */
export function isFocusKey(e) {
  if (e.ctrlKey || e.metaKey || e.altKey) return false;
  return /^[a-z]$/i.test(e.key)
    ? e.key.toLowerCase() === "f"
    : e.code === "KeyF";
}

/** 창이 떠 있는지. 떠 있으면 뒤의 맵이 단축키로 바뀌지 않게 한다 */
export const isDialogOpen = () =>
  document.querySelector("dialog[open]") !== null;
