import type { GameAppDto } from "@/domain/studio/api";

/** 비공개로 바꾸기 전에 묻는 말. 제작자가 이미 공개를 내린 게임이면 바뀌는 것이 다르다 */
export const getHideQuestion = (game: GameAppDto) =>
  game.publishedAt
    ? `'${game.title}'을(를) 비공개로 바꿀까요?\n목록에서 빠지고 새로 들어올 수 없으며, 제작자가 다시 발행할 수도 없습니다. 지금 플레이 중인 사람도 모두 나가게 됩니다.`
    : `'${game.title}'을(를) 비공개로 바꿀까요?\n제작자가 다시 공개하거나 발행할 수 없게 됩니다.`;
