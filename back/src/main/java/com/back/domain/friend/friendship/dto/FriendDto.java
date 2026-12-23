package com.back.domain.friend.friendship.dto;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.member.member.entity.Member;

/**
 * 친구 목록의 한 줄.
 *
 * @param friendshipId 친구 관계 ID. 친구를 삭제할 때 쓴다.
 * @param memberId     친구의 회원 ID
 * @param profileImgUrl 프로필 사진. 없으면 기본 이미지 (MemberDto와 같다)
 * @param online       친구가 지금 접속해 있는지. 화면을 하나라도 열어 두면(STOMP 연결이 있으면) true
 * @param playingGame  친구가 지금 플레이 중인 게임. 방에 들어가 있지 않으면 null
 */
public record FriendDto(
        long friendshipId,
        long memberId,
        String nickname,
        String profileImgUrl,
        boolean online,
        PlayingGameDto playingGame
) {
    public FriendDto(Friendship friendship, Member friend, boolean online, PlayingGameDto playingGame) {
        this(
                friendship.getId(),
                friend.getId(),
                friend.getName(),
                friend.getProfileImgUrlOrDefault(),
                online,
                playingGame
        );
    }
}
