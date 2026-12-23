// 로그인한 뒤 돌아갈 주소. 로그인·회원가입 화면 주소의 ?next= 로 넘긴다. (예: /members/login?next=%2Fplay%2F3)
// 이 파일은 다른 것을 가져오지 않는 순수 함수만 둔다. Node에서 바로 테스트하려는 것이다 (tests/auth/nextPath.test.mjs).
// 주소에서 next를 읽는 훅은 useNextPath.ts에 있다.

export const NEXT_PARAM = "next";

// 1차 검사: 글자 모양.
// - "/"로 시작해야 한다. "https://..." 같은 전체 주소는 받지 않는다.
// - "//evil.com"과 "/\evil.com"은 브라우저가 다른 사이트 주소로 읽는다.
// - 탭·줄바꿈 같은 제어 문자는 브라우저가 주소에서 지워서 "/\t/evil.com"이 "//evil.com"이 된다.
const SAFE_PATH = /^\/(?!\/)[^\\\u0000-\u001f]*$/;

// 2차 검사에서 주소를 정리할 때만 쓰는 기준 주소. 실제 사이트 주소와는 상관없다.
const BASE = "http://localhost";

/**
 * 이 사이트 안의 경로면 정리한 경로를, 아니면 null을 돌려준다.
 * next는 주소에 실려 오는 값이라 누구나 만들어 보낼 수 있으므로, 다른 사이트로 보내는 값은 버린다.
 *
 * 글자 모양만 보면 안 된다. "/.//evil.com", "/play/..//evil.com", "/%2e%2e//evil.com"은 "/"로 시작하지만
 * 브라우저가 "."과 ".."을 정리하면 "//evil.com"이 되고, 이것은 다른 사이트 주소다.
 * 그래서 브라우저와 같은 규칙(URL)으로 한 번 정리한 뒤의 값을 검사하고, 정리한 값을 돌려준다.
 */
export const toSafeNextPath = (raw: string | null | undefined) => {
  if (!raw || !SAFE_PATH.test(raw)) return null;

  let url: URL;
  try {
    url = new URL(raw, BASE);
  } catch {
    return null;
  }

  // 정리한 뒤에도 같은 사이트여야 하고, 경로가 "//"로 시작하면 안 된다.
  if (url.origin !== BASE || url.pathname.startsWith("//")) return null;

  return url.pathname + url.search + url.hash;
};

const withNext = (path: string, next: string | null) =>
  next ? `${path}?${NEXT_PARAM}=${encodeURIComponent(next)}` : path;

// next가 없으면 그냥 로그인 화면 주소다. 로그인하면 홈으로 간다.
export const loginUrl = (next: string | null = null) =>
  withNext("/members/login", toSafeNextPath(next));

export const joinUrl = (next: string | null = null) =>
  withNext("/members/join", toSafeNextPath(next));

// 소셜 로그인 뒤 돌아갈 수 있는 곳. 백엔드(CustomOAuth2LoginSuccessHandler)가 허용하는 것과 같아야 한다.
// 소셜 로그인은 백엔드가 주소를 바꿔 주므로(리다이렉트), 허용한 모양의 주소만 받는다. 지금은 플레이 화면뿐이다.
// 쿼리가 붙은 주소(/play/3?room=…, /play/3?draft=1)는 받지 않아서, 그때는 메인으로 돌아간다.
const SOCIAL_NEXT_PATH = /^\/play\/\d+$/;

export const toSocialNextPath = (next: string | null) =>
  next && SOCIAL_NEXT_PATH.test(next) ? next : null;
