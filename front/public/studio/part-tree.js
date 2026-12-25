// 탐색기의 블록 목록과, 이름으로 거르는 칸. 무엇을 골랐는지는 editor.js 가 안다.
import { filterByName, filterNote } from "./part-filter.js";

const $ = (id) => document.getElementById(id);

const treeFilter = $("tree-filter");
let getParts, getSelected, pick;

/**
 * @param callbacks.getParts 맵의 모든 블록을 주는 함수
 * @param callbacks.getSelected 고른 블록의 id(Set)를 주는 함수
 * @param callbacks.pick 목록에서 누른 블록의 id 와 마우스 이벤트를 받는 함수
 */
export function mountTree(callbacks) {
  ({ getParts, getSelected, pick } = callbacks);
  treeFilter.addEventListener("input", renderTree);
  treeFilter.addEventListener("keydown", (e) => {
    if (e.key !== "Escape") return;
    const clear = () => {
      treeFilter.value = "";
      renderTree();
    };
    // 한글은 마지막 글자가 늘 조합 중이다. 지운 뒤에 입력기가 그 글자를 다시 넣을 수 있어 조합이 끝나면 한 번 더 지운다
    if (e.isComposing)
      treeFilter.addEventListener("compositionend", clear, { once: true });
    clear();
  });
}

/** 이름으로 거르는 칸에 적힌 글자 */
export const treeQuery = () => treeFilter.value;

/** 탐색기에 보이는 블록. 이름으로 거르는 중이면 일부만이다 */
const partsInTree = () => filterByName(getParts(), treeFilter.value);

export function renderTree() {
  const selected = getSelected();
  const ul = $("tree");
  ul.replaceChildren();
  const parts = partsInTree();
  // 블록이 하나도 없는 맵에서는 거르지 않아도 목록이 비어 있다
  const note = treeFilter.value.trim() ? filterNote(parts, selected) : "";
  $("tree-note").textContent = note;
  $("tree-note").hidden = !note;
  for (const part of parts) {
    const li = document.createElement("li");
    li.className = "tree-item" + (selected.has(part.id) ? " selected" : "");
    li.textContent =
      (part.kind === "Spawn" ? "🚩 " : "🟫 ") +
      part.name +
      (part.locked ? " 🔒" : "");
    li.onclick = (e) => pick(part.id, e);
    ul.appendChild(li);
  }
}
