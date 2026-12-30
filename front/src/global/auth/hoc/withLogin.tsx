"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";

import { useAuthContext } from "@/global/auth/hooks/useAuth";
import { loginUrl } from "@/global/auth/nextPath";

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
// 로그인하면 보던 화면으로 돌아온다. 충전 성공 화면은 주소의 결제 정보로 승인을 요청하므로 쿼리까지 넘긴다.
function LoginRequired() {
  const router = useRouter();

  // 주소는 링크를 누를 때 읽는다. Next는 화면을 그린 다음에 주소창을 바꿔서, 그리는 중에 읽으면 이전 화면 주소가 나올 수 있다.
  // useSearchParams를 쓰면 회원 화면을 모두 Suspense로 감싸야 해서 쓰지 않는다. (next.config.ts의 cacheComponents 설정)
  const goToLogin = (e: { preventDefault: () => void }) => {
    e.preventDefault();
    router.push(loginUrl(window.location.pathname + window.location.search));
  };

  return (
    <div className="flex flex-1 flex-col items-center justify-center gap-4 p-4 text-center">
      <p>로그인 후 이용할 수 있어요.</p>
      <div className="flex w-full max-w-xs flex-col gap-2">
        <Link
          // 새 탭으로 열 때는 onNavigate가 불리지 않아 이 주소로 간다. 그때는 로그인하면 홈으로 간다.
          href={loginUrl()}
          onNavigate={goToLogin}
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
