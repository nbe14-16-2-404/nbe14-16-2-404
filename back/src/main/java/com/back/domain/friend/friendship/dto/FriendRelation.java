package com.back.domain.friend.friendship.dto;

import com.back.domain.friend.friendship.entity.Friendship;

/**
 * 회원 검색 결과에서, 찾은 회원과 나의 관계. 화면이 이 값으로 버튼(요청·수락·취소)을 고른다.
 */
public enum FriendRelation {
    // 아무 관계 없음. 친구 요청을 보낼 수 있다.
    NONE,
    // 이미 친구
    FRIEND,
    // 내가 요청을 보냈고 상대가 아직 수락하지 않음
    REQUEST_SENT,
    // 상대가 나에게 요청을 보냈고 내가 아직 수락하지 않음
    REQUEST_RECEIVED;

    /**
     * @param friendship 나와 상대의 관계. 없으면 null
     * @param myId       내 회원 ID
     */
    public static FriendRelation of(Friendship friendship, long myId) {
        if (friendship == null) return NONE;
        if (friendship.isAccepted()) return FRIEND;

        return friendship.getRequester().getId() == myId ? REQUEST_SENT : REQUEST_RECEIVED;
    }
}
