package com.back.domain.play.report;

import java.time.LocalDateTime;

/** 한 게임의 처리되지 않은 신고 수와 마지막으로 신고한 시각 */
public record GameReportCount(long gameAppId, long reportCount, LocalDateTime lastReportedAt) {
}
