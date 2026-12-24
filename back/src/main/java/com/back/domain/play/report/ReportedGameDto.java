package com.back.domain.play.report;

import com.back.domain.play.game.dto.GameAppDto;

import java.time.LocalDateTime;

/** 처리되지 않은 신고가 있는 게임. 운영자에게만 준다 */
public record ReportedGameDto(GameAppDto game, long reportCount, LocalDateTime lastReportedAt) {
}
