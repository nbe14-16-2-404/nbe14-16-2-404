package com.back.domain.dm.read.dto;

/**
 * 한 상대에게서 받고 아직 읽지 않은 메시지의 개수.
 *
 * @param memberId 상대 회원의 id
 * @param count    안 읽은 개수. 1 이상
 */
public record DmUnreadCountDto(long memberId, long count) {
}
