package com.back.domain.member.record.repository;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * 회원의 전적(내 대전 목록·내 기록·랭킹)을 조회하는 읽기 전용 리포지토리.
 * 대전을 만들고 바꾸는 일은 GameRepository가 맡고, 여기서는 조회만 한다.
 */
public interface MemberRecordRepository extends Repository<Game, Long> {
    // 회원의 대전 목록. 정렬은 pageable로 받는다.
    Page<Game> findByMemberIdAndStatus(long memberId, GameStatus status, Pageable pageable);
}
