package com.back.domain.member.record.dto;

/**
 * 랭킹 한 줄.
 *
 * @param rank    순위. 승률과 승리 수가 같으면 같은 순위다
 * @param winRate 승률 (0~100, 소수 첫째 자리)
 */
public record RankingDto(
        int rank,
        long memberId,
        String nickname,
        String profileImgUrl,
        int winCount,
        int totalGames,
        double winRate
) {
    public RankingDto(int rank, RankingRow row) {
        this(
                rank,
                row.member().getId(),
                row.member().getNickname(),
                row.member().getProfileImgUrlOrDefault(),
                (int) row.winCount(),
                (int) row.totalGames(),
                GameCount.winRate(row.winCount(), row.totalGames())
        );
    }
}
