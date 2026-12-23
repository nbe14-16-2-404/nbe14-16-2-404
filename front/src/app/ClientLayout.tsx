"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";

import { Suspense, useState } from "react";

import { useAuthContext } from "@/global/auth/hooks/useAuth";

import SideMenu, { SideMenuItems } from "./SideMenu";

const loginLink = (
  <Link
    href="/members/login"
    className="rounded border border-gray-700 px-3 py-1 text-sm hover:bg-gray-100"
  >
    로그인
  </Link>
);

// 게스트에게 보여 주는 머리말 버튼. 로그인·회원가입 화면에서는 로그인 버튼 대신 닫기(✕)를 보여 준다.
// usePathname은 주소에 따라 달라지는 값이라, 빌드할 때 미리 그리는 화면(/games/[id] 등)에서는
// Suspense 안에 있어야 한다. 그래서 이 부분만 따로 떼어 Suspense로 감싼다.
function GuestHeaderAction() {
  const pathname = usePathname();

  const isAuthPage =
    pathname === "/members/login" || pathname === "/members/join";

  if (!isAuthPage) return loginLink;

  return (
    <Link
      href="/"
      aria-label="닫기"
      className="rounded px-2 py-1 text-gray-500 hover:bg-gray-100"
    >
      ✕
    </Link>
  );
}

export default function ClientLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  const {
    loginMember,
    isAuthChecked,
    isLogin,
    logout: _logout,
  } = useAuthContext();
  const router = useRouter();
  // 왼쪽 메뉴를 펼칠지. 버튼을 누르기 전(null)에는 넓은 화면에서만 펼친다.
  const [isMenuOpen, setIsMenuOpen] = useState<boolean | null>(null);

  const menuVisibility =
    isMenuOpen === null ? "hidden md:flex" : isMenuOpen ? "flex" : "hidden";

  // 버튼을 처음 누를 때는 지금 보이는 상태(넓은 화면이면 펼침)의 반대로 바꾼다.
  const toggleMenu = () => {
    setIsMenuOpen(
      (isOpen) => !(isOpen ?? window.matchMedia("(min-width: 768px)").matches),
    );
  };

  const logout = () => {
    _logout(() => router.replace("/"));
  };

  return (
    <div className="flex flex-1 flex-col">
      <header className="flex items-center gap-3 border-b border-gray-300 px-4 py-3">
        <button
          type="button"
          onClick={toggleMenu}
          aria-label="메뉴 열기·닫기"
          className="rounded px-2 py-1 hover:bg-gray-100"
        >
          ☰
        </button>
        <Link href="/" className="mr-auto text-lg font-bold">
          어의없네
        </Link>
        {/* 로그인 확인 전에는 버튼을 숨긴다. 로그인한 사용자에게 "로그인" 버튼이 깜빡이지 않게 하되, 자리는 지켜서 머리말 높이가 변하지 않게 한다. */}
        {!isAuthChecked && <div className="invisible">{loginLink}</div>}
        {isAuthChecked && !isLogin && (
          <Suspense fallback={loginLink}>
            <GuestHeaderAction />
          </Suspense>
        )}
        {isLogin && (
          <div className="flex items-center gap-2 text-sm">
            <Link
              href="/members/me"
              className="flex items-center gap-2 rounded p-1 hover:bg-gray-100"
            >
              <img
                src={loginMember.profileImgUrl}
                width="24"
                alt=""
                className="aspect-[1/1] rounded-full object-cover"
              />
              <span>{loginMember.name}님</span>
            </Link>
            <button
              onClick={logout}
              className="rounded border border-gray-300 px-3 py-1 hover:bg-gray-100"
            >
              로그아웃
            </button>
          </div>
        )}
      </header>
      <div className="flex flex-1">
        <nav
          aria-label="메뉴"
          className={`${menuVisibility} w-36 shrink-0 flex-col gap-1 border-r border-gray-300 p-2`}
        >
          <Suspense fallback={<SideMenuItems pathname={null} />}>
            <SideMenu />
          </Suspense>
        </nav>
        <div className="flex min-w-0 flex-1 flex-col">
          {/* 대부분의 화면은 모바일 폭을 기준으로 만들어서 가운데에 좁게 둔다.
              넓게 쓰는 화면(로비)은 맨 바깥 요소에 data-wide를 붙이면 폭 제한이 풀린다. */}
          <main className="mx-auto flex w-full max-w-md flex-1 flex-col has-[[data-wide]]:max-w-none">
            {children}
          </main>
          <footer className="p-4 text-center text-xs text-gray-400">
            <Link href="/privacy" className="hover:underline">
              개인정보처리방침
            </Link>
          </footer>
        </div>
      </div>
    </div>
  );
}
