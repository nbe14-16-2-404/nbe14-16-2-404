// 스크립트 오류가 난 곳(파일과 줄)을 읽는 규칙. 에디터와 플레이 화면(PlayHud.tsx)이 함께 쓴다.
// 플레이 화면에 에디터 코드가 딸려 가지 않게, 이 파일은 다른 파일을 불러오지 않는다.

/**
 * 서버(ServerScript)는 오류 메시지 끝에 "(shop.js:3)"처럼 난 곳을 붙인다. 줄을 알 수 없으면 "(server.js)"만 붙인다.
 * @param {string} message
 * @returns {{ text: string, name: string | null, line: number | null }} text 는 위치를 뺀 메시지. 줄이 없으면 line 은 null, 위치가 없으면 name 도 null
 */
export function parseErrorLocation(message) {
  const found = /^(.*) \(([\p{L}\p{N}_-]{1,40})\.js(?::(\d+))?\)$/su.exec(
    message,
  );
  if (!found) return { text: message, name: null, line: null };
  const [, text, name, line] = found;
  return { text, name, line: line ? Number(line) : null };
}

/**
 * 에디터 주소에 붙일 값. 아래 readLocationParams 가 다시 읽는다. 주소 전체는 src/domain/studio/api.ts 의 editorUrl 이 만든다.
 * @param {{ name: string, line: number | null }} location
 * @returns {Record<string, string>}
 */
export function toLocationParams({ name, line }) {
  return line === null ? { file: name } : { file: name, line: String(line) };
}

/**
 * 에디터 주소에서 toLocationParams 가 붙인 값을 읽는다.
 * @param {string} search 주소의 ? 뒤쪽
 * @returns {{ name: string, line: number | null } | null} line 이 없으면 null(파일만 연다). 파일이 없거나 줄이 1 이상의 정수가 아니면 통째로 null
 */
export function readLocationParams(search) {
  const params = new URLSearchParams(search);
  const name = params.get("file");
  const line = params.get("line");
  if (!name || (line !== null && !/^[1-9]\d{0,8}$/.test(line))) return null;
  return { name, line: line === null ? null : Number(line) };
}
