"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";

import { useDmUnread } from "@/domain/dm/DmUnreadProvider";
import { badgeText, totalUnread } from "@/domain/dm/unread";
import { useAuthContext } from "@/global/auth/hooks/useAuth";

// 왼쪽 메뉴. memberOnly 메뉴는 게스트에게 자물쇠를 보여 주고, 누르면 로그인 화면으로 안내한다.
const MENUS = [
  { href: "/", label: "홈", memberOnly: false },
  { href: "/game-apps", label: "게임", memberOnly: false },
  { href: "/games", label: "끝말잇기", memberOnly: false },
  { href: "/studio", label: "내 게임", memberOnly: true },
  { href: "/friends", label: "친구", memberOnly: true },
  { href: "/dm", label: "메시지", memberOnly: true },
  { href: "/shop", label: "상점", memberOnly: true },
  { href: "/wallet", label: "지갑", memberOnly: true },
  { href: "/inventory", label: "인벤토리", memberOnly: true },
  { href: "/vocabularies", label: "단어장", memberOnly: true },
  { href: "/rankings", label: "랭킹", memberOnly: true },
  { href: "/members/me", label: "프로필", memberOnly: true },
];

// 안 읽은 메시지 개수를 옆에 보여 줄 메뉴
const DM_HREF = "/dm";

const ADMIN_MENU = { href: "/adm/games", label: "게임 관리" };

const ITEM_CLASS = "rounded px-3 py-2 text-left text-sm hover:bg-gray-100";

// 지금 보고 있는 화면의 메뉴인지. 홈은 주소가 정확히 "/"일 때만이고, 나머지는 하위 주소(/game-apps/3)도 포함한다.
const isCurrent = (pathname: string | null, href: string) =>
  pathname !== null &&
  (pathname === href || (href !== "/" && pathname.startsWith(`${href}/`)));

type Props = {
  // 메뉴를 눌러 다른 화면으로 갈 때 부른다. (좁은 화면에서 메뉴를 닫는 데 쓴다)
  onNavigate: () => void;
};

// pathname이 null이면 어느 메뉴도 강조하지 않는다. (주소를 아직 모를 때 보여 주는 모양)
export function SideMenuItems({
  pathname,
  onNavigate,
}: Props & { pathname: string | null }) {
  const router = useRouter();
  const { isAuthChecked, isLogin, isAdmin } = useAuthContext();
  // 안 읽은 DM 개수. 메시지 화면을 열어 두지 않아도 메뉴에서 새 메시지가 온 것을 알 수 있다.
  const unreadDmCount = totalUnread(useDmUnread().counts);

  const guideLogin = () => {
    alert("회원만 이용할 수 있어요. 로그인 화면으로 이동할게요.");
    onNavigate();
    router.push("/members/login");
  };

  // 로그인 확인 전에는 게스트로 단정하지 않는다. 회원이 새로고침할 때 자물쇠가 깜빡이지 않게 한다.
  // 확인 전에 누른 게스트는 각 회원 화면의 로그인 안내(withLogin)를 보게 된다.
  const isGuest = isAuthChecked && !isLogin;

  const menus = isAdmin
    ? [...MENUS, { ...ADMIN_MENU, memberOnly: true }]
    : MENUS;

  return (
    <>
      {menus.map(({ href, label, memberOnly }) =>
        memberOnly && isGuest ? (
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
            onClick={onNavigate}
            aria-current={isCurrent(pathname, href) ? "page" : undefined}
            className={`${ITEM_CLASS} flex items-center justify-between gap-2 ${isCurrent(pathname, href) ? "bg-gray-100 font-bold" : ""}`}
          >
            {label}
            {href === DM_HREF && unreadDmCount > 0 && (
              <span
                aria-label={`안 읽은 메시지 ${unreadDmCount}개`}
                className="rounded-full bg-red-600 px-2 text-xs font-normal text-white"
              >
                {badgeText(unreadDmCount)}
              </span>
            )}
          </Link>
        ),
      )}
    </>
  );
}

// usePathname은 주소에 따라 달라지는 값이라, 빌드할 때 미리 그리는 화면(/games/[id] 등)에서는
// Suspense 안에 있어야 한다. 그래서 주소를 읽는 부분만 이 컴포넌트로 떼어 둔다.
export default function SideMenu({ onNavigate }: Props) {
  return <SideMenuItems pathname={usePathname()} onNavigate={onNavigate} />;
}
