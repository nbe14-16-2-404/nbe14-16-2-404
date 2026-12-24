// 탐색기에서 이름으로 블록을 거르는 계산. 화면(DOM)을 모르는 부분이라 editor.js 에서 떼어 놓았다.

/** 이름에 그 글자가 들어간 블록만 순서대로 고른다. 대소문자와 앞뒤 빈칸은 무시하고, 빈칸뿐이면 모두 돌려준다 */
export function filterByName(parts, query) {
  const text = query.trim().toLowerCase();
  return [...parts].filter((part) => part.name.toLowerCase().includes(text));
}

/** Ctrl+A 로 고를 블록. 잠긴 블록은 맵에서 고를 때처럼 뺀다. 걸러서 안 보이는 블록은 모르고 지울 수 있어 뺀다. 탐색기가 없으면(맵 크게 보기) 거르는 중인 것도 모르므로 모두 고른다 */
export function selectAllTargets(parts, { query, isTreeHidden }) {
  return filterByName(parts, isTreeHidden ? "" : query).filter(
    (part) => !part.locked,
  );
}

/** 목록 위에 보여 줄 안내. 안 보이는 블록도 골라져 있으면 함께 옮겨지고 지워지므로 그 수를 알린다. 알릴 것이 없으면 빈 글 */
export function filterNote(shown, selected) {
  const notes = [];
  if (!shown.length) notes.push("맞는 블록이 없습니다.");
  const hidden =
    selected.size - shown.filter((part) => selected.has(part.id)).length;
  if (hidden) notes.push(`고른 블록 중 ${hidden}개는 이 목록에 안 보입니다.`);
  return notes.join(" ");
}
