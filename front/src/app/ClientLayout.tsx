"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";

import { Suspense, useState } from "react";

import { useDmUnread } from "@/domain/dm/DmUnreadProvider";
import { badgeText, totalUnread } from "@/domain/dm/unread";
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

// 넓게 쓰는 화면(로비)의 주소
const WIDE_PATHS = ["/"];

// 지금 주소가 넓게 쓰는 화면이면 바로 뒤의 <main>(peer-data-[wide])의 폭 제한을 푸는 표시.
// 화면 안의 요소로 판단하면 안 된다. cacheComponents 설정에서는 링크로 떠난 화면이 지워지지 않고
// 숨겨진 채 <main> 안에 남아서, 로비를 한 번 거치면 다른 화면에서도 폭 제한이 풀린다.
// usePathname을 쓰므로 Suspense 안에 둔다. (GuestHeaderAction의 설명 참고)
function WideMarker() {
  const isWide = WIDE_PATHS.includes(usePathname());

  return <span hidden className="peer" data-wide={isWide ? "" : undefined} />;
}

// 메뉴 버튼의 안 읽은 개수는 메뉴가 보이지 않을 때만 띄운다. 메뉴의 보임(menuVisibility)과 반대다.
// 버튼을 누르기 전(null)에는 좁은 화면에서만 메뉴가 접혀 있다.
const BADGE_VISIBILITY: Record<string, string> = {
  null: "md:hidden",
  true: "hidden",
  false: "",
};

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

  const unreadDmCount = totalUnread(useDmUnread().counts);

  const menuVisibility =
    isMenuOpen === null ? "hidden md:flex" : isMenuOpen ? "flex" : "hidden";

  // 버튼을 처음 누를 때는 지금 보이는 상태(넓은 화면이면 펼침)의 반대로 바꾼다.
  const toggleMenu = () => {
    setIsMenuOpen(
      (isOpen) => !(isOpen ?? window.matchMedia("(min-width: 768px)").matches),
    );
  };

  // 좁은 화면에서는 메뉴가 본문 옆자리를 차지하므로, 메뉴로 다른 화면에 가면 다시 접는다.
  const closeMenuOnNarrowScreen = () => {
    if (!window.matchMedia("(min-width: 768px)").matches) setIsMenuOpen(null);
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
          aria-label={
            unreadDmCount > 0
              ? `메뉴 열기·닫기 (안 읽은 메시지 ${unreadDmCount}개)`
              : "메뉴 열기·닫기"
          }
          className="relative rounded px-2 py-1 hover:bg-gray-100"
        >
          ☰
          {/* 좁은 화면에서는 메뉴가 접혀 있어 "메시지" 옆의 개수가 보이지 않는다. 메뉴를 여는 버튼에도 보여 준다.
              넓은 화면에서 메뉴를 접었을 때도 마찬가지라, 메뉴가 보이지 않을 때만 띄운다. */}
          {unreadDmCount > 0 && (
            <span
              aria-hidden="true"
              className={`absolute -top-1 -right-2 rounded-full bg-red-600 px-1.5 text-[10px] leading-4 text-white ${BADGE_VISIBILITY[String(isMenuOpen)]}`}
            >
              {badgeText(unreadDmCount)}
            </span>
          )}
        </button>
        <Link href="/" className="mr-auto shrink-0">
          {/* width와 height는 원본 크기. 비율을 미리 알려 줘서, 이미지가 늦게 와도 머리말이 밀리지 않는다.
              좁은 화면에서는 로고를 줄여, 로그인한 사용자의 닉네임이 들어갈 자리를 남긴다 */}
          <img
            src="/brand/logo.png"
            alt="어의없네"
            width={338}
            height={108}
            className="h-7 w-auto md:h-9"
          />
        </Link>
        {/* 로그인 확인 전에는 버튼을 숨긴다. 로그인한 사용자에게 "로그인" 버튼이 깜빡이지 않게 하되, 자리는 지켜서 머리말 높이가 변하지 않게 한다. */}
        {!isAuthChecked && <div className="invisible">{loginLink}</div>}
        {isAuthChecked && !isLogin && (
          <Suspense fallback={loginLink}>
            <GuestHeaderAction />
          </Suspense>
        )}
        {isLogin && (
          // flex 안의 요소는 내용보다 작아지지 않으므로, min-w-0을 줘야 긴 닉네임이 말줄임(truncate)된다
          <div className="flex min-w-0 items-center gap-2 text-sm">
            <Link
              href="/members/me"
              className="flex min-w-0 items-center gap-2 rounded p-1 hover:bg-gray-100"
            >
              <img
                src={loginMember.profileImgUrl}
                width="24"
                alt=""
                className="aspect-[1/1] shrink-0 rounded-full object-cover"
              />
              <span className="truncate">{loginMember.name}님</span>
            </Link>
            <button
              onClick={logout}
              className="shrink-0 rounded border border-gray-300 px-3 py-1 hover:bg-gray-100"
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
          <Suspense
            fallback={
              <SideMenuItems
                pathname={null}
                onNavigate={closeMenuOnNarrowScreen}
              />
            }
          >
            <SideMenu onNavigate={closeMenuOnNarrowScreen} />
          </Suspense>
        </nav>
        <div className="flex min-w-0 flex-1 flex-col">
          {/* 대부분의 화면은 모바일 폭을 기준으로 만들어서 가운데에 좁게 둔다.
              넓게 쓰는 화면(WIDE_PATHS)에서만 폭 제한이 풀린다. */}
          <Suspense fallback={null}>
            <WideMarker />
          </Suspense>
          <main className="mx-auto flex w-full max-w-md flex-1 flex-col peer-data-[wide]:max-w-none">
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
