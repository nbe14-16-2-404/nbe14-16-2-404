package com.back.domain.member.record.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.member.record.dto.GameCount;
import com.back.domain.member.record.dto.MemberStatsDto;
import com.back.domain.member.record.repository.MemberRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MemberRecordService {
    // 끝난 대전이 이 판수 이상인 회원만 랭킹에 든다.
    public static final int RANKING_MIN_GAMES = 10;

    private final MemberRecordRepository memberRecordRepository;

    // 회원의 기록. 끝난 대전만 센다.
    @Transactional(readOnly = true)
    public MemberStatsDto findStats(long memberId) {
        GameCount count = memberRecordRepository.countFinishedGames(memberId);

        int totalGames = (int) count.totalGames();
        int winCount = (int) count.winCount();

        return new MemberStatsDto(
                totalGames,
                winCount,
                totalGames - winCount,
                winRate(winCount, totalGames),
                findRank(totalGames, winCount),
                memberRecordRepository.findLongestChain(memberId)
        );
    }

    // 승률 (0~100, 소수 첫째 자리까지 반올림). 판수가 0이면 0
    public static double winRate(long winCount, long totalGames) {
        if (totalGames == 0) return 0;

        return Math.round(winCount * 1000.0 / totalGames) / 10.0;
    }

    // 랭킹 순위: 나보다 앞서는 회원 수 + 1. 승률과 승리 수가 같으면 같은 순위다.
    // 판수가 랭킹 기준에 못 미치면 null
    private Integer findRank(int totalGames, int winCount) {
        if (totalGames < RANKING_MIN_GAMES) return null;

        return (int) memberRecordRepository.countMembersAhead(RANKING_MIN_GAMES, totalGames, winCount) + 1;
    }

    // 회원의 끝난 대전 목록. 최근에 끝난 순. page는 1부터 센다.
    @Transactional(readOnly = true)
    public Page<Game> findFinishedGames(long memberId, int page, int pageSize) {
        return memberRecordRepository.findByMemberIdAndStatus(
                memberId,
                GameStatus.FINISHED,
                PageRequest.of(page - 1, pageSize, Sort.by(Sort.Order.desc("endedAt"), Sort.Order.desc("id")))
        );
    }
}
