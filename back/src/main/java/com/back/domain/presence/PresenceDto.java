package com.back.domain.presence;

/**
 * 친구의 접속 상태가 바뀌었을 때 /user/queue/presence 로 보내는 메시지.
 *
 * @param memberId 접속 상태가 바뀐 친구의 회원 ID
 * @param status   ONLINE(접속함) 또는 OFFLINE(모든 탭을 닫음)
 */
public record PresenceDto(long memberId, PresenceStatus status) {
}
