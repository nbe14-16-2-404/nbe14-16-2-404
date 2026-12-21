import createClient from "openapi-fetch";

import type { paths } from "@/global/backend/apiV1/schema";

// 백엔드를 직접 부르지 않고 프론트 자기 주소로 부른다. next.config.ts의 rewrites가 백엔드로 넘긴다.
// (다른 사이트로 직접 부르면 SameSite=Strict 인증 쿠키가 실리지 않는다)
// 클라이언트 컴포넌트("use client") 전용이다. 상대 경로라서 서버 컴포넌트·Route Handler(Node fetch)에서는
// "Invalid URL"로 실패한다. 서버에서 백엔드를 불러야 하면 NEXT_PUBLIC_API_BASE_URL로 별도 클라이언트를 만든다.
const client = createClient<paths>({
  baseUrl: "",
  credentials: "include",
});

// 로그인이 필요한 요청이 401로 거절됐을 때 알리는 이벤트 이름. useAuth가 듣고 로그인 상태를 정리한다.
// 여기서는 React 상태(로그인 정보)를 만질 수 없어서 이벤트로 넘긴다.
export const UNAUTHORIZED_EVENT = "auth:unauthorized";

// 401이어도 여기서 알리지 않는 요청.
// - 로그인: 아이디·비밀번호가 틀린 것이지 로그인이 풀린 것이 아니다.
// - 내 정보: 화면을 열 때 로그인 여부를 묻는 요청이라 useAuth가 응답을 직접 처리한다.
// - 로그아웃: 실패 안내를 로그아웃 쪽이 직접 띄운다. 여기서도 알리면 안내가 두 번 뜬다.
const UNAUTHORIZED_IGNORED_PATHS = [
  "/api/v1/members/login",
  "/api/v1/members/me",
  "/api/v1/members/logout",
];

client.use({
  async onResponse({ request, response }) {
    if (response.status !== 401) return;
    if (UNAUTHORIZED_IGNORED_PATHS.includes(new URL(request.url).pathname))
      return;

    // 본문은 한 번만 읽을 수 있으므로 복사본에서 읽는다. 원래 응답은 요청한 화면이 그대로 받는다.
    const body = await response
      .clone()
      .json()
      .catch(() => null);

    window.dispatchEvent(
      new CustomEvent<string | undefined>(UNAUTHORIZED_EVENT, {
        detail: body?.resultCode,
      }),
    );
  },
});

export default client;
