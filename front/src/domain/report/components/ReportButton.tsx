import Link from "next/link";

import { useState } from "react";

import { type PublicGameAppDto, gameAppUrl } from "@/domain/gameApp/api";
import { useAuthContext } from "@/global/auth/hooks/useAuth";
import { loginUrl } from "@/global/auth/nextPath";

import ReportDialog from "./ReportDialog";

// 게임 상세 맨 아래의 신고 버튼. 자기 게임에는 보이지 않는다.
export default function ReportButton({ game }: { game: PublicGameAppDto }) {
  const { isAuthChecked, isLogin, loginMember } = useAuthContext();
  const [state, setState] = useState<"idle" | "open" | "sent" | "needsLogin">(
    "idle",
  );

  // 로그인 확인 전에는 자기 게임인지 몰라서 보여 주지 않는다.
  if (!isAuthChecked || (isLogin && loginMember.id === game.ownerId))
    return null;

  return (
    <div className="flex flex-col items-end gap-1 text-xs text-gray-500">
      <button
        type="button"
        onClick={() => setState(isLogin ? "open" : "needsLogin")}
        className="underline"
      >
        신고
      </button>

      <p role="status">
        {state === "sent" && "신고를 보냈어요. 운영자가 확인할게요."}
        {state === "needsLogin" && (
          <>
            로그인하면 신고할 수 있어요.{" "}
            <Link href={loginUrl(gameAppUrl(game.id))} className="underline">
              로그인
            </Link>
          </>
        )}
      </p>

      {state === "open" && (
        <ReportDialog
          gameId={game.id}
          onSent={() => setState("sent")}
          onClose={() => setState("idle")}
        />
      )}
    </div>
  );
}
