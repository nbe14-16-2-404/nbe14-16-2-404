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

export default client;
