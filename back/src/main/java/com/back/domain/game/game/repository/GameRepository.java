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

    // 대전 시작 때 정리할 진행 중인 대전도 잠그고 읽는다. 같은 대전을 단어 제출·기권이 동시에 끝내도 결과를 덮어쓰지 않게 한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Game> findWithLockByMemberAndStatus(Member member, GameStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Game> findWithLockByGuestTokenAndStatus(String guestToken, GameStatus status);
}
