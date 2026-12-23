// 로그인한 뒤 돌아갈 주소. 로그인·회원가입 화면 주소의 ?next= 로 넘긴다. (예: /members/login?next=%2Fplay%2F3)
import { useSearchParams } from "next/navigation";

const NEXT_PARAM = "next";

// 이 사이트 안의 경로만 받는다. 주소는 누구나 만들어 보낼 수 있으므로, 다른 사이트로 보내는 값은 버린다.
// - "/"로 시작해야 한다. "https://..." 같은 전체 주소는 받지 않는다.
// - "//evil.com"과 "/\evil.com"은 브라우저가 다른 사이트 주소로 읽는다.
// - 탭·줄바꿈 같은 제어 문자는 브라우저가 주소에서 지워서 "/\t/evil.com"이 "//evil.com"이 된다.
const SAFE_PATH = /^\/(?!\/)[^\\\u0000-\u001f]*$/;

export const toSafeNextPath = (raw: string | null | undefined) =>
  raw && SAFE_PATH.test(raw) ? raw : null;

const withNext = (path: string, next: string | null) =>
  next ? `${path}?${NEXT_PARAM}=${encodeURIComponent(next)}` : path;

// next가 없으면 그냥 로그인 화면 주소다. 로그인하면 홈으로 간다.
export const loginUrl = (next: string | null = null) =>
  withNext("/members/login", toSafeNextPath(next));

export const joinUrl = (next: string | null = null) =>
  withNext("/members/join", toSafeNextPath(next));

// 지금 주소의 next. 없거나 받을 수 없는 값이면 null.
export const useNextPath = () =>
  toSafeNextPath(useSearchParams().get(NEXT_PARAM));

// 소셜 로그인 뒤 돌아갈 수 있는 곳. 백엔드(CustomOAuth2LoginSuccessHandler)가 허용하는 것과 같아야 한다.
// 소셜 로그인은 백엔드가 주소를 바꿔 주므로(리다이렉트), 허용한 모양의 주소만 받는다. 지금은 플레이 화면뿐이다.
const SOCIAL_NEXT_PATH = /^\/play\/\d+$/;

export const toSocialNextPath = (next: string | null) =>
  next && SOCIAL_NEXT_PATH.test(next) ? next : null;
