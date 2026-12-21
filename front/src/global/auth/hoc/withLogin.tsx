"use client";

import Link from "next/link";

import { useAuthContext } from "@/global/auth/hooks/useAuth";

export default function withLogin<P extends object>(
  Component: React.ComponentType<P>,
) {
  return function WithLoginComponent(props: P) {
    const { isAuthChecked, isLogin } = useAuthContext();

    // 로그인 확인 전에는 안내를 띄우지 않는다. 로그인한 사용자가 새로고침할 때 안내가 깜빡이지 않게 한다.
    if (!isAuthChecked) {
      return null;
    }

    if (!isLogin) {
      return <LoginRequired />;
    }

    return <Component {...props} />;
  };
}

// 로그아웃 상태로 회원 화면(단어장·내 기록·랭킹) 주소에 들어왔을 때 보이는 안내.
function LoginRequired() {
  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 p-4 text-center">
      <p>로그인 후 이용할 수 있어요.</p>
      <div className="flex w-full max-w-xs flex-col gap-2">
        <Link
          href="/members/login"
          className="rounded bg-gray-700 p-3 text-center text-white hover:bg-gray-800"
        >
          로그인
        </Link>
        <Link href="/" className="text-sm text-gray-500 underline">
          메인으로
        </Link>
      </div>
    </div>
  );
}
