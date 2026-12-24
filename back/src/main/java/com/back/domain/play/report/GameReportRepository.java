package com.back.domain.play.report;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Optional;

public interface GameReportRepository extends JpaRepository<GameReport, Long> {
    Optional<GameReport> findByGameAppIdAndMemberId(long gameAppId, long memberId);

    long countByGameAppIdAndResolvedAtIsNull(long gameAppId);

    /** 처리되지 않은 신고를 게임마다 합친다. 최근에 신고된 순 */
    @Query(value = """
            select new com.back.domain.play.report.GameReportCount(r.gameAppId, count(r), max(r.modifiedAt))
            from GameReport r
            where r.resolvedAt is null
            group by r.gameAppId
            order by max(r.modifiedAt) desc, r.gameAppId desc
            """,
            countQuery = "select count(distinct r.gameAppId) from GameReport r where r.resolvedAt is null")
    Page<GameReportCount> countUnresolvedByGame(Pageable pageable);

    /** 한 게임의 처리되지 않은 신고. 최근에 신고한 순. 신고한 회원의 닉네임까지 한 번에 읽는다. */
    @Query(value = """
            select new com.back.domain.play.report.GameReportDto(r.id, r.modifiedAt, m.id, m.nickname, r.reason, r.detail)
            from GameReport r
            join Member m on m.id = r.memberId
            where r.gameAppId = :gameAppId and r.resolvedAt is null
            order by r.modifiedAt desc, r.id desc
            """,
            countQuery = "select count(r) from GameReport r where r.gameAppId = :gameAppId and r.resolvedAt is null")
    Page<GameReportDto> findUnresolved(long gameAppId, Pageable pageable);

    /** seenUntil까지 들어온 신고만 처리됨으로 바꾼다. 게임 행을 잠근 뒤에 부른다. */
    @Modifying
    @Query("""
            update GameReport r
            set r.resolvedAt = :resolvedAt
            where r.gameAppId = :gameAppId and r.resolvedAt is null and r.modifiedAt <= :seenUntil
            """)
    void resolveUntil(long gameAppId, LocalDateTime seenUntil, LocalDateTime resolvedAt);

    /** 게임의 신고를 모두 처리됨으로 바꾼다. 게임 행을 잠근 뒤에 부른다. */
    @Modifying
    @Query("update GameReport r set r.resolvedAt = :resolvedAt where r.gameAppId = :gameAppId and r.resolvedAt is null")
    void resolveAll(long gameAppId, LocalDateTime resolvedAt);
}
