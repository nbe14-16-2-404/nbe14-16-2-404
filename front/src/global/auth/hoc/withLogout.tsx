"use client";

import { useAuthContext } from "@/global/auth/hooks/useAuth";

export default function withLogout<P extends object>(
  Component: React.ComponentType<P>,
) {
  return function WithLogoutComponent(props: P) {
    const { isAuthChecked, isLogin } = useAuthContext();

    // 로그인 확인 전에는 아무것도 그리지 않는다. 로그인한 사용자가 새로고침할 때 로그인 폼이 깜빡이지 않게 한다.
    if (!isAuthChecked) {
      return null;
    }

    if (isLogin) {
      return <div>이미 로그인 되었습니다.</div>;
    }

    return <Component {...props} />;
  };
}
