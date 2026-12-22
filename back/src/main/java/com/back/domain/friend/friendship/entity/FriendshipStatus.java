package com.back.domain.friend.friendship.entity;

/**
 * 친구 관계의 상태. 거절하거나 삭제하면 행을 지우므로 그 상태는 따로 두지 않는다.
 */
public enum FriendshipStatus {
    // 요청을 보냈고 아직 수락하지 않았다.
    PENDING,
    // 수락해서 친구가 됐다.
    ACCEPTED
}
