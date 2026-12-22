package com.back.domain.friend.friendship.dto;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.member.member.entity.Member;

import java.time.LocalDateTime;

/**
 * 받은 요청·보낸 요청 목록의 한 줄.
 *
 * @param requestId     친구 요청 ID. 수락·거절·취소할 때 쓴다.
 * @param memberId      상대 회원 ID. 받은 요청이면 보낸 사람, 보낸 요청이면 받는 사람
 * @param profileImgUrl 프로필 사진. 없으면 기본 이미지 (MemberDto와 같다)
 * @param createdAt     요청한 때
 */
public record FriendRequestDto(
        long requestId,
        long memberId,
        String nickname,
        String profileImgUrl,
        LocalDateTime createdAt
) {
    public FriendRequestDto(Friendship friendship, Member other) {
        this(
                friendship.getId(),
                other.getId(),
                other.getName(),
                other.getProfileImgUrlOrDefault(),
                friendship.getCreatedAt()
        );
    }
}
