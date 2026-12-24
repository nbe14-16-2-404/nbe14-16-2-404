package com.back.domain.dm.message.dto;

import com.back.domain.dm.message.entity.DmMessage;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * DM 한 개. API 응답과 실시간 수신(/user/queue/dm)에 같은 모양을 쓴다.
 *
 * @param id        메시지 id. 보낸 순서대로 커진다. 기록 조회의 cursor로도 쓴다.
 * @param createdAt 보낸 시각. 시간대(오프셋)를 붙여 내보낸다. DB에는 시간대 없는 서버 시각으로 남아 있어서
 *                  그대로 내보내면 브라우저가 자기 시간대의 시각으로 읽는다.
 */
public record DmMessageDto(
        long id,
        long senderId,
        long receiverId,
        String content,
        OffsetDateTime createdAt
) {
    public DmMessageDto(DmMessage message) {
        this(
                message.getId(),
                // 회원은 id만 읽는다. id는 지연 로딩 없이 읽을 수 있다.
                message.getSender().getId(),
                message.getReceiver().getId(),
                message.getContent(),
                message.getCreatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime()
        );
    }
}
