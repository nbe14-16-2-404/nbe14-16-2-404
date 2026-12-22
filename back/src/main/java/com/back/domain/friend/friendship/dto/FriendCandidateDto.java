package com.back.domain.friend.friendship.dto;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.member.member.entity.Member;

/**
 * 친구 추가를 위한 회원 검색 결과의 한 줄.
 *
 * @param memberId      찾은 회원 ID. 친구 요청을 보낼 때 쓴다.
 * @param profileImgUrl 프로필 사진. 없으면 기본 이미지 (MemberDto와 같다)
 * @param relation      나와의 관계
 * @param friendshipId  나와의 친구 관계(요청 포함) ID. 수락·거절·취소·삭제할 때 쓴다. 관계가 없으면 null
 */
public record FriendCandidateDto(
        long memberId,
        String nickname,
        String profileImgUrl,
        FriendRelation relation,
        Long friendshipId
) {
    /**
     * @param friendship 나와 이 회원의 관계. 없으면 null
     * @param myId       내 회원 ID
     */
    public FriendCandidateDto(Member member, Friendship friendship, long myId) {
        this(
                member.getId(),
                member.getName(),
                member.getProfileImgUrlOrDefault(),
                FriendRelation.of(friendship, myId),
                friendship == null ? null : friendship.getId()
        );
    }
}
