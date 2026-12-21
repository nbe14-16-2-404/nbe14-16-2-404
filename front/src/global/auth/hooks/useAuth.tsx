import { createContext, use, useEffect, useState } from "react";

import { components } from "@/global/backend/apiV1/schema";
import client, { UNAUTHORIZED_EVENT } from "@/global/backend/client";

type MemberDto = components["schemas"]["MemberDto"];

// 로그인 정보(apiKey)가 무효가 됐을 때의 응답 코드.
// apiKey는 로그인할 때마다 새로 발급되므로, 다른 기기에서 로그인하면 이 기기의 로그인이 풀린다.
const INVALID_API_KEY = "401-3";

const OTHER_DEVICE_LOGIN_MESSAGE =
  "다른 기기에서 로그인해서 이 기기는 로그아웃됐어요. 다시 로그인해 주세요.";

// 개발 모드에서는 effect가 두 번 실행되므로 안내가 두 번 뜨지 않게 막는다.
let isLoggedOutNoticeShown = false;

export default function useAuth() {
  const [loginMember, setLoginMember] = useState<MemberDto>(
    null as unknown as MemberDto,
  );
  // 첫 /members/me 응답이 오기 전에는 로그인 여부를 모른다. 이때 isLogin은 false라서 따로 구분한다.
  const [isAuthChecked, setIsAuthChecked] = useState(false);
  const isLogin = loginMember !== null;
  const isAdmin = isLogin && loginMember.isAdmin;

  useEffect(() => {
    client
      .GET("/api/v1/members/me")
      .then((res) => {
        if (res.error) {
          const resultCode = (res.error as { resultCode?: string }).resultCode;

          if (resultCode === INVALID_API_KEY && !isLoggedOutNoticeShown) {
            isLoggedOutNoticeShown = true;
            alert(OTHER_DEVICE_LOGIN_MESSAGE);
          }

          return;
        }

        setLoginMember(res.data);
      })
      // 요청 자체가 실패해도(서버 다운·오프라인) 확인은 끝난 것으로 본다. 그래야 회원 화면이 빈 채로 멈추지 않고 로그인 안내가 뜬다.
      .finally(() => setIsAuthChecked(true));
  }, []);

  // 화면을 열어 둔 사이에 로그인이 풀린 경우(다른 기기 로그인, 다른 탭에서 로그아웃 등).
  // 요청이 401로 거절되면 로그인 정보를 지우고 알린다. 회원 화면은 로그인 안내로 바뀐다.
  useEffect(() => {
    // 로그인하지 않은 상태의 401은 원래 그런 것이므로 듣지 않는다.
    if (!isLogin) return;

    const handleUnauthorized = (e: Event) => {
      setLoginMember(null as unknown as MemberDto);
      alert(
        (e as CustomEvent<string | undefined>).detail === INVALID_API_KEY
          ? OTHER_DEVICE_LOGIN_MESSAGE
          : "로그인이 풀렸어요. 다시 로그인해 주세요.",
      );
    };

    // 한 화면이 요청을 여러 개 보내 401이 연달아 와도 안내는 한 번만 띄운다. (once: 한 번 듣고 스스로 해제)
    window.addEventListener(UNAUTHORIZED_EVENT, handleUnauthorized, {
      once: true,
    });

    return () =>
      window.removeEventListener(UNAUTHORIZED_EVENT, handleUnauthorized);
  }, [isLogin]);

  const clearLoginMember = () => {
    setLoginMember(null as unknown as MemberDto);
  };

  const logout = (onSuccess: () => void) => {
    client.DELETE("/api/v1/members/logout").then((res) => {
      if (res.error) {
        alert(res.error.msg);
        return;
      }

      clearLoginMember();

      onSuccess();
    });
  };

  return {
    isAuthChecked,
    isLogin,
    isAdmin,
    loginMember,
    logout,
    setLoginMember,
    clearLoginMember,
  };
}

export const AuthContext = createContext<ReturnType<typeof useAuth>>(
  null as unknown as ReturnType<typeof useAuth>,
);

export function AuthProvider({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  const authState = useAuth();

  return <AuthContext value={authState}>{children}</AuthContext>;
}

export function useAuthContext() {
  const authState = use(AuthContext);

  if (authState === null) throw new Error("AuthContext is not found");

  return authState;
}
