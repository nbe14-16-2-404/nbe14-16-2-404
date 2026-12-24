package com.back.domain.dm.message.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * DM 기록 한 쪽 (커서 페이징).
 *
 * @param messages   최근 것부터. 화면은 뒤집어서 오래된 것을 위에 그린다.
 * @param nextCursor 더 오래된 메시지가 있으면 다음 요청의 cursor로 넘길 값. 없으면 null
 */
public record DmMessagePageDto(
        List<DmMessageDto> messages,
        @Schema(nullable = true) Long nextCursor
) {
}
