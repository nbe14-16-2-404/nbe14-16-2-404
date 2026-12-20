package com.back.domain.member.record.dto;

import com.back.domain.member.member.entity.Member;

// 랭킹 조회 결과 한 줄: 회원과 그 회원의 끝난 대전 수, 승리 수
public record RankingRow(Member member, long totalGames, long winCount) {
    // 승률과 승리 수가 같으면 같은 순위다. 승률은 나눗셈 없이 비교한다: a/b = c/d  <=>  a*d = c*b
    public boolean isTiedWith(RankingRow other) {
        return winCount == other.winCount
                && winCount * other.totalGames == other.winCount * totalGames;
    }
}
