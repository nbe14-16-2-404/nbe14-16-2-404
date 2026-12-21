package com.back.domain.member.record.dto;

// 끝난 대전의 전체 판수와 승리 수 (조회 결과를 담는 용도)
public record GameCount(long totalGames, long winCount) {
    public double winRate() {
        return winRate(winCount, totalGames);
    }

    // 승률 (0~100, 소수 첫째 자리까지 반올림). 판수가 0이면 0
    public static double winRate(long winCount, long totalGames) {
        if (totalGames == 0) return 0;

        return Math.round(winCount * 1000.0 / totalGames) / 10.0;
    }
}
