package com.back.domain.play.playcount;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface GamePlayRepository extends JpaRepository<GamePlay, Long> {
    /**
     * 다시 들어온 것을 기록한다. 마지막 입장이 countBefore보다 뒤면 시각만 바꾸고 횟수는 올리지 않는다.
     * 읽고 나서 고치면 동시에 들어온 기록이 겹칠 수 있어, 확인과 더하기를 update 한 번으로 한다.
     *
     * @return 처음 들어온 회원이라 고칠 줄이 없으면 0
     */
    @Transactional
    @Modifying
    @Query("""
            update GamePlay p
            set p.playCount = p.playCount + case when p.lastPlayedAt <= :countBefore then 1 else 0 end,
                p.lastPlayedAt = :playedAt
            where p.gameAppId = :gameAppId and p.memberId = :memberId
            """)
    int recordAgain(long gameAppId, long memberId, LocalDateTime playedAt, LocalDateTime countBefore);

    @Query("""
            select new com.back.domain.play.playcount.PlayCount(p.gameAppId, sum(p.playCount), count(p))
            from GamePlay p
            where p.gameAppId in :gameAppIds
            group by p.gameAppId
            """)
    List<PlayCount> countByGameAppIds(Collection<Long> gameAppIds);
}
