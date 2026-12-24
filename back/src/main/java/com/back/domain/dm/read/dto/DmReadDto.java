package com.back.domain.dm.read.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 읽음으로 표시한 결과.
 *
 * @param memberId          대화 상대의 id
 * @param lastReadMessageId 지금 읽은 곳. 이 대화에서 아직 읽음으로 표시한 것이 없으면 null
 * @param unreadCount       표시한 뒤 이 상대에게서 남은 안 읽은 개수. 그사이 새 메시지가 왔으면 0이 아니다.
 */
public record DmReadDto(
        long memberId,
        @Schema(nullable = true) Long lastReadMessageId,
        long unreadCount
) {
}
