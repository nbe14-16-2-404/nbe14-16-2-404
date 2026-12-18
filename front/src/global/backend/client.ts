import createClient from "openapi-fetch";

import type { paths } from "@/global/backend/apiV1/schema";

// 백엔드를 직접 부르지 않고 프론트 자기 주소로 부른다. next.config.ts의 rewrites가 백엔드로 넘긴다.
// (다른 사이트로 직접 부르면 SameSite=Strict 인증 쿠키가 실리지 않는다)
const client = createClient<paths>({
  baseUrl: "",
  credentials: "include",
});

export default client;
