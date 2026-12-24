// 누른 키를 스크립트(players.onKey)에 보낼지 정하는 규칙. 실제 입력은 playSession이 받고, 서버(Room.onKey)가 한 번 더 확인한다.

/**
 * 서버에 보낼 키(대문자나 숫자 한 글자). 스크립트가 받지 않는 키이거나 누르고 있어서 되풀이된 것이면 null.
 * 한글 입력 상태에서는 e.key가 "ㄷ"이라서 자판의 자리인 e.code("KeyE", "Digit1")로 본다.
 */
export function keyToSend(
  e: Pick<KeyboardEvent, "code" | "repeat">,
  listened: ReadonlySet<string>,
) {
  if (e.repeat) return null;
  const key = /^(?:Key([A-Z])|Digit([0-9]))$/.exec(e.code);
  const name = key && (key[1] ?? key[2]);
  return name && listened.has(name) ? name : null;
}
