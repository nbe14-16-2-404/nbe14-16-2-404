package com.back.domain.dm.read.dto;

import java.util.List;

/**
 * 내 안 읽은 메시지.
 *
 * @param total  안 읽은 메시지의 합
 * @param counts 상대별 개수. 안 읽은 것이 있는 상대만 들어 있다.
 */
public record DmUnreadDto(long total, List<DmUnreadCountDto> counts) {
    public DmUnreadDto(List<DmUnreadCountDto> counts) {
        this(counts.stream().mapToLong(DmUnreadCountDto::count).sum(), counts);
    }
}
