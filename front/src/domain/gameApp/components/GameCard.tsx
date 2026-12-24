import Link from "next/link";

import { type GameAppDto, gameAppUrl } from "@/domain/gameApp/api";

// 로비와 최근 플레이한 게임의 카드. 누르면 게임 상세로 간다.
// 게임 정보에 썸네일이 아직 없어서, 그림 자리에는 2D/3D만 적어 둔다.
export default function GameCard({
  game,
  href = gameAppUrl(game.id),
}: {
  game: GameAppDto;
  href?: string;
}) {
  return (
    <Link
      href={href}
      className="flex flex-col overflow-hidden rounded-lg border border-gray-300 hover:border-gray-700"
    >
      <div className="flex aspect-video items-center justify-center bg-gray-200 text-sm text-gray-500">
        {game.dimension.toUpperCase()}
      </div>
      <div className="flex flex-col gap-0.5 p-2">
        <span className="truncate text-sm font-bold">{game.title}</span>
        <span className="truncate text-xs text-gray-500">{game.ownerName}</span>
      </div>
    </Link>
  );
}
