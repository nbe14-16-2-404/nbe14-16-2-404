package com.back.domain.play.report;

import java.time.LocalDateTime;

/** 신고 하나. 신고한 사람이 들어 있어 운영자에게만 준다 */
public record GameReportDto(
        long id,
        LocalDateTime reportedAt,
        long reporterId,
        String reporterName,
        GameReportReason reason,
        String detail
) {
}
