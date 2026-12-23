"use client";

import { toSocialNextPath } from "@/global/auth/nextPath";

const PROVIDERS = [
  { code: "kakao", label: "카카오로 시작" },
  { code: "google", label: "구글로 시작" },
  { code: "naver", label: "네이버로 시작" },
];

// 소셜 로그인 버튼 묶음. 로그인에 성공하면 메인으로 돌아온다.
// next가 플레이 화면 주소(/play/3)면 그 화면으로 돌아온다. 그 밖의 next는 쓰지 않고 메인으로 간다.
export default function SocialLoginLinks({
  next = null,
}: {
  next?: string | null;
}) {
  const frontendBaseUrl = process.env.NEXT_PUBLIC_FRONTEND_BASE_URL as string;
  // 백엔드는 돌아올 주소로 프론트 주소 그대로(끝에 "/" 없음), /members/me, /play/{게임 번호}만 허용한다.
  // 하나라도 다르면 "/"로 바꿔 버리므로 끝에 "/"를 붙이지 않는다.
  const redirectUrl = encodeURIComponent(
    frontendBaseUrl + (toSocialNextPath(next) ?? ""),
  );

  return (
    <div className="flex flex-col gap-2">
      {PROVIDERS.map(({ code, label }) => (
        // 소셜 로그인도 프론트 주소로 시작한다(rewrites로 백엔드에 넘어감). 그래야 로그인 쿠키가 프론트 주소에 붙는다.
        <a
          key={code}
          href={`/oauth2/authorization/${code}?redirectUrl=${redirectUrl}`}
          className="rounded border border-gray-700 p-3 text-center hover:bg-gray-100"
        >
          {label}
        </a>
      ))}
    </div>
  );
}
