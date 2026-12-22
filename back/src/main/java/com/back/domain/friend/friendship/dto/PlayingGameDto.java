package com.back.domain.friend.friendship.dto;

/**
 * 친구가 지금 플레이 중인 게임과 방.
 *
 * @param gameAppId 게임 ID
 * @param gameTitle 게임 제목
 * @param roomId    방 ID. "같이 하기"로 그 방에 들어갈 때 쓴다.
 */
public record PlayingGameDto(
        long gameAppId,
        String gameTitle,
        String roomId
) {
}
