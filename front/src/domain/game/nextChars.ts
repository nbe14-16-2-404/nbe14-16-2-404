// 다음에 이을 수 있는 글자(game.nextChars)를 화면 문구로 바꾸는 함수.
// 대전 화면의 안내와 입력창 안내가 같은 모양을 쓰도록 한곳에 둔다.

/**
 * 다음 단어가 시작할 수 있는 글자들을 안내 문구로 만든다.
 * 서버가 원래 글자를 항상 첫 번째로 주므로 순서를 바꾸지 않는다.
 * 예: ["력", "역"] → `"력" 또는 "역"`, ["교"] → `"교"`
 */
export function formatNextChars(nextChars: string[]): string {
  return nextChars.map((char) => `"${char}"`).join(" 또는 ");
}
