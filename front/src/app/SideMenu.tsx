"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";

import { useAuthContext } from "@/global/auth/hooks/useAuth";

// 왼쪽 메뉴. memberOnly 메뉴는 게스트에게 자물쇠를 보여 주고, 누르면 로그인 화면으로 안내한다.
const MENUS = [
  { href: "/", label: "홈", memberOnly: false },
  { href: "/game-apps", label: "게임", memberOnly: false },
  { href: "/games", label: "끝말잇기", memberOnly: false },
  { href: "/studio", label: "내 게임", memberOnly: true },
  { href: "/friends", label: "친구", memberOnly: true },
  { href: "/vocabularies", label: "단어장", memberOnly: true },
  { href: "/rankings", label: "랭킹", memberOnly: true },
  { href: "/members/me", label: "프로필", memberOnly: true },
];

const ADMIN_MENU = { href: "/adm/games", label: "게임 관리" };

const ITEM_CLASS = "rounded px-3 py-2 text-left text-sm hover:bg-gray-100";

// 지금 보고 있는 화면의 메뉴인지. 홈은 주소가 정확히 "/"일 때만이고, 나머지는 하위 주소(/game-apps/3)도 포함한다.
const isCurrent = (pathname: string | null, href: string) =>
  pathname !== null &&
  (pathname === href || (href !== "/" && pathname.startsWith(`${href}/`)));

// pathname이 null이면 어느 메뉴도 강조하지 않는다. (주소를 아직 모를 때 보여 주는 모양)
export function SideMenuItems({ pathname }: { pathname: string | null }) {
  const router = useRouter();
  const { isLogin, isAdmin } = useAuthContext();

  const guideLogin = () => {
    alert("회원만 이용할 수 있어요. 로그인 화면으로 이동할게요.");
    router.push("/members/login");
  };

  const menus = isAdmin
    ? [...MENUS, { ...ADMIN_MENU, memberOnly: true }]
    : MENUS;

  return (
    <>
      {menus.map(({ href, label, memberOnly }) =>
        memberOnly && !isLogin ? (
          <button
            key={href}
            type="button"
            onClick={guideLogin}
            className={`${ITEM_CLASS} text-gray-500`}
            aria-label={`${label} (회원 전용)`}
          >
            {label} 🔒
          </button>
        ) : (
          <Link
            key={href}
            href={href}
            aria-current={isCurrent(pathname, href) ? "page" : undefined}
            className={`${ITEM_CLASS} ${isCurrent(pathname, href) ? "bg-gray-100 font-bold" : ""}`}
          >
            {label}
          </Link>
        ),
      )}
    </>
  );
}

// usePathname은 주소에 따라 달라지는 값이라, 빌드할 때 미리 그리는 화면(/games/[id] 등)에서는
// Suspense 안에 있어야 한다. 그래서 주소를 읽는 부분만 이 컴포넌트로 떼어 둔다.
export default function SideMenu() {
  return <SideMenuItems pathname={usePathname()} />;
}
