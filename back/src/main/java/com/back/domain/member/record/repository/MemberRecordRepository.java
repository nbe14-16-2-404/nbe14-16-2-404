package com.back.domain.member.record.repository;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.member.record.dto.GameCount;
import com.back.domain.member.record.dto.RankingRow;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 회원의 전적(내 대전 목록·내 기록·랭킹)을 조회하는 읽기 전용 리포지토리.
 * 대전을 만들고 바꾸는 일은 GameRepository가 맡고, 여기서는 조회만 한다.
 */
public interface MemberRecordRepository extends Repository<Game, Long> {
    // 회원의 대전 목록. 정렬은 pageable로 받는다.
    Page<Game> findByMemberIdAndStatus(long memberId, GameStatus status, Pageable pageable);

    // 회원의 끝난 대전 수와 승리 수
    @Query("""
            select new com.back.domain.member.record.dto.GameCount(
                count(g),
                coalesce(sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end), 0L)
            )
            from Game g
            where g.member.id = :memberId
              and g.status = com.back.domain.game.game.entity.GameStatus.FINISHED
            """)
    GameCount countFinishedGames(@Param("memberId") long memberId);

    // 회원의 끝난 대전 중 가장 길게 이은 판의 턴 수. 턴이 하나도 없으면 0
    @Query("""
            select coalesce(max(t.turnNumber), 0)
            from GameTurn t
            where t.game.member.id = :memberId
              and t.game.status = com.back.domain.game.game.entity.GameStatus.FINISHED
            """)
    int findLongestChain(@Param("memberId") long memberId);

    // 랭킹에서 이 전적보다 앞서는 회원 수.
    // 끝난 대전이 minGames판 이상인 회원 중, 승률이 더 높거나 승률이 같고 승리 수가 더 많은 회원을 센다.
    // 승률은 나눗셈 없이 비교한다: a승/b판 > c승/d판  <=>  a*d > c*b
    @Query("""
            select count(*) from (
                select g.member.id as memberId
                from Game g
                where g.member is not null
                  and g.status = com.back.domain.game.game.entity.GameStatus.FINISHED
                group by g.member.id
                having count(g) >= :minGames
                   and (
                        sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end) * :totalGames
                            > :winCount * count(g)
                        or (
                            sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end) * :totalGames
                                = :winCount * count(g)
                            and sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end) > :winCount
                        )
                   )
            ) ahead
            """)
    long countMembersAhead(
            @Param("minGames") long minGames,
            @Param("totalGames") long totalGames,
            @Param("winCount") long winCount
    );

    // 랭킹: 끝난 대전이 minGames판 이상인 회원을 승률 높은 순, 승률이 같으면 승리 수 많은 순으로.
    // 그래도 같으면 페이지가 바뀌어도 순서가 흔들리지 않게 회원 id 순으로 둔다.
    // 승률은 double로 나눈다. 그냥 나누면 DB마다 소수 자릿수가 달라, 승률이 근소하게 다른 회원이
    // 같은 값으로 잘려 순서가 순위(countMembersAhead)와 어긋날 수 있다.
    @Query(
            value = """
                    select new com.back.domain.member.record.dto.RankingRow(m, count(g), sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end))
                    from Game g
                    join g.member m
                    where g.status = com.back.domain.game.game.entity.GameStatus.FINISHED
                    group by m
                    having count(g) >= :minGames
                    order by cast(sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end) as double) / cast(count(g) as double) desc, sum(case when g.result = com.back.domain.game.game.entity.GameResult.WIN then 1L else 0L end) desc, m.id asc
                    """,
            countQuery = """
                    select count(*) from (
                        select g.member.id as memberId
                        from Game g
                        where g.member is not null
                          and g.status = com.back.domain.game.game.entity.GameStatus.FINISHED
                        group by g.member.id
                        having count(g) >= :minGames
                    ) ranked
                    """
    )
    Page<RankingRow> findRankings(@Param("minGames") long minGames, Pageable pageable);
}
