package com.back.domain.member.record.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 내 기록. 끝난 대전만 센다.
 *
 * @param winRate      승률 (0~100, 소수 첫째 자리)
 * @param rank         랭킹 순위. 전체 판수가 랭킹 기준에 못 미치면 null
 * @param longestChain 최고 기록. 한 판에서 사용자와 봇이 이은 전체 턴 수의 최댓값, 기록이 없으면 0
 */
public record MemberStatsDto(
        int totalGames,
        int winCount,
        int loseCount,
        double winRate,
        @Schema(nullable = true) Integer rank,
        int longestChain
) {
}
