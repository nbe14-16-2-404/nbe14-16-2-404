package com.back.domain.member.record.dto;

// 끝난 대전의 전체 판수와 승리 수 (조회 결과를 담는 용도)
public record GameCount(long totalGames, long winCount) {
}
