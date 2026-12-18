import type { NextConfig } from "next";

// 백엔드 주소. 브라우저는 이 주소를 직접 부르지 않고, 아래 rewrites로 프론트 서버를 거쳐 간다.
// 끝의 "/"는 지운다. 남기면 "https://x.onrender.com//api/..."처럼 경로가 깨진다.
const apiBaseUrl = process.env.NEXT_PUBLIC_API_BASE_URL?.replace(/\/+$/, "");

// 값이 없으면 프록시 주소가 "undefined/api/..."가 되어 모든 API가 엉뚱한 곳으로 간다. 빌드할 때 바로 알린다.
// 단, 저장소의 front/.env에 로컬 주소가 들어 있어 보통은 여기 걸리지 않는다. 운영은 Vercel 환경변수로 백엔드 주소를 덮어써야 한다.
if (!apiBaseUrl) {
  throw new Error(
    "NEXT_PUBLIC_API_BASE_URL이 필요합니다. 백엔드 주소를 넣어 주세요. (예: http://localhost:8080)",
  );
}

const nextConfig: NextConfig = {
  /* config options here */
  cacheComponents: true,
  partialPrefetching: true,
  reactCompiler: true,
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
  // 인증 쿠키(apiKey·accessToken·guestToken)는 SameSite=Strict라, 프론트와 백엔드가 다른 사이트면
  // (운영: vercel.app ↔ onrender.com) 브라우저가 API 요청에 쿠키를 싣지 않는다.
  // 그래서 API와 소셜 로그인 경로를 프론트 주소로 받아 백엔드로 넘겨, 브라우저에는 같은 사이트로 보이게 한다.
  async rewrites() {
    return ["/api/:path*", "/oauth2/:path*", "/login/oauth2/:path*"].map(
      (source) => ({
        source,
        destination: `${apiBaseUrl}${source}`,
      }),
    );
  },
};

export default nextConfig;
