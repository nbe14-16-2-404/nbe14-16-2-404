"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";

import { useAuthContext } from "@/global/auth/hooks/useAuth";

const FEATURES = [
  "기다림 없이 봇과 1:1",
  "표준국어대사전으로 검증",
  "마음에 드는 단어는 단어장에 저장",
];

// 하단 메뉴. memberOnly 메뉴는 게스트에게 자물쇠를 보여 주고, 누르면 로그인 화면으로 안내한다.
const MENUS = [
  { href: "/games", label: "게임", memberOnly: false },
  { href: "/game-apps", label: "둘러보기", memberOnly: false },
  { href: "/vocabularies", label: "단어장", memberOnly: true },
  { href: "/rankings", label: "랭킹", memberOnly: true },
  { href: "/friends", label: "친구", memberOnly: true },
  { href: "/studio", label: "만들기", memberOnly: true },
];

// 메인 화면(①)
export default function Page() {
  const router = useRouter();
  const { isLogin, isAdmin, loginMember } = useAuthContext();

  const guideLogin = () => {
    alert("회원만 이용할 수 있어요. 로그인 화면으로 이동할게요.");
    router.push("/members/login");
  };

  return (
    <div className="flex flex-1 flex-col gap-4 p-4">
      <div className="flex h-36 items-center justify-center rounded-lg bg-gray-200 text-gray-500">
        로고 / 일러스트
      </div>

      <div className="text-center">
        <p className="font-bold">&quot;어의없게 지지 마세요&quot;</p>
        <p className="text-sm text-gray-500">
          봇과 끝말잇기하며 모르는 단어를 단어장에 모아요
        </p>
      </div>

      {isLogin ? (
        <>
          <p className="text-center text-sm">
            {loginMember.name}님, 한 판 어때요?
          </p>
          <Link
            href="/games"
            className="rounded bg-gray-700 p-3 text-center text-white hover:bg-gray-800"
          >
            대전 시작
          </Link>
        </>
      ) : (
        <>
          <Link
            href="/games"
            className="rounded bg-gray-700 p-3 text-center text-white hover:bg-gray-800"
          >
            게스트로 바로 시작
          </Link>
          <Link
            href="/members/login"
            className="rounded border border-gray-700 p-3 text-center hover:bg-gray-100"
          >
            로그인하고 시작
          </Link>
        </>
      )}

      <ul className="rounded-lg border border-gray-300 p-3 text-sm text-gray-500">
        {FEATURES.map((feature) => (
          <li key={feature}>✔ {feature}</li>
        ))}
      </ul>

      <nav className="mt-auto flex justify-around pt-4 text-sm text-gray-500">
        {MENUS.map(({ href, label, memberOnly }) =>
          memberOnly && !isLogin ? (
            <button
              key={href}
              onClick={guideLogin}
              className="rounded p-2 hover:bg-gray-100"
              aria-label={`${label} (회원 전용)`}
            >
              {label} 🔒
            </button>
          ) : (
            <Link
              key={href}
              href={href}
              className="rounded p-2 hover:bg-gray-100"
            >
              {label}
            </Link>
          ),
        )}
        {isAdmin && (
          <Link href="/adm/games" className="rounded p-2 hover:bg-gray-100">
            게임 관리
          </Link>
        )}
      </nav>
    </div>
  );
}
