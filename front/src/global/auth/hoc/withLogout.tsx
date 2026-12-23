"use client";

import { useRouter } from "next/navigation";

import { Suspense, useEffect } from "react";

import { useAuthContext } from "@/global/auth/hooks/useAuth";
import { useNextPath } from "@/global/auth/useNextPath";

export default function withLogout<P extends object>(
  Component: React.ComponentType<P>,
) {
  function Guard(props: P) {
    const router = useRouter();
    const { isAuthChecked, isLogin } = useAuthContext();
    // 로그인한 뒤 돌아갈 곳 (주소의 ?next=)
    const next = useNextPath();

    // 이미 로그인한 채로 돌아갈 곳이 있는 주소를 열었으면 그곳으로 보낸다.
    // 예: 공유받은 게임 링크에서 로그인 화면으로 왔는데, 다른 탭에서 먼저 로그인한 경우.
    // 돌아갈 곳이 없으면 지금처럼 안내만 보여 준다.
    const shouldGoNext = isAuthChecked && isLogin && next !== null;

    useEffect(() => {
      if (shouldGoNext) router.replace(next);
    }, [shouldGoNext, next, router]);

    // 로그인 확인 전에는 아무것도 그리지 않는다. 로그인한 사용자가 새로고침할 때 로그인 폼이 깜빡이지 않게 한다.
    if (!isAuthChecked) {
      return null;
    }

    if (isLogin) {
      return <div>이미 로그인 되었습니다.</div>;
    }

    return <Component {...props} />;
  }

  // 주소 값(useSearchParams)을 읽으므로 Suspense로 감싼다. (next.config.ts의 cacheComponents 설정)
  // 로그인 확인 전에는 어차피 아무것도 그리지 않으므로 기다리는 동안 보여 줄 것도 없다.
  return function WithLogoutComponent(props: P) {
    return (
      <Suspense fallback={null}>
        <Guard {...props} />
      </Suspense>
    );
  };
}
