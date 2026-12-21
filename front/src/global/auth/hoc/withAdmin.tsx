"use client";

import { useAuthContext } from "@/global/auth/hooks/useAuth";

export default function withAdmin<P extends object>(
  Component: React.ComponentType<P>,
) {
  return function WithAdminComponent(props: P) {
    const { isAuthChecked, isLogin, isAdmin } = useAuthContext();

    // 로그인 확인 전에는 안내를 띄우지 않는다. 관리자가 새로고침할 때 안내가 깜빡이지 않게 한다.
    if (!isAuthChecked) {
      return null;
    }

    if (!isLogin) {
      return <div>로그인 후 이용해주세요.</div>;
    }

    if (!isAdmin) {
      return <div>관리자 권한이 없습니다.</div>;
    }

    return <Component {...props} />;
  };
}
