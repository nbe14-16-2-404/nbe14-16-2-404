package com.back.domain.game.game.repository;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.member.member.entity.Member;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface GameRepository extends JpaRepository<Game, Long> {
    List<Game> findByMemberAndStatus(Member member, GameStatus status);

    List<Game> findByGuestTokenAndStatus(String guestToken, GameStatus status);

    // 대전 행을 잠그고 조회한다 (SELECT ... FOR UPDATE). 같은 대전을 바꾸는 요청이 동시에 오면 차례로 처리된다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Game> findWithLockById(long id);
}
