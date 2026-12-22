package com.back.domain.friend.friendship.dto;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.member.member.entity.Member;

/**
 * 친구 목록의 한 줄.
 *
 * @param friendshipId 친구 관계 ID. 친구를 삭제할 때 쓴다.
 * @param memberId     친구의 회원 ID
 * @param profileImgUrl 프로필 사진. 없으면 기본 이미지 (MemberDto와 같다)
 * @param playingGame  친구가 지금 플레이 중인 게임. 방에 들어가 있지 않으면 null
 */
public record FriendDto(
        long friendshipId,
        long memberId,
        String nickname,
        String profileImgUrl,
        PlayingGameDto playingGame
) {
    public FriendDto(Friendship friendship, Member friend, PlayingGameDto playingGame) {
        this(
                friendship.getId(),
                friend.getId(),
                friend.getName(),
                friend.getProfileImgUrlOrDefault(),
                playingGame
        );
    }
}
