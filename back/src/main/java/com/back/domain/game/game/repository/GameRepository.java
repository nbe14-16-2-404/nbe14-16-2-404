package com.back.domain.game.game.repository;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.member.member.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GameRepository extends JpaRepository<Game, Long> {
    List<Game> findByMemberAndStatus(Member member, GameStatus status);

    List<Game> findByGuestTokenAndStatus(String guestToken, GameStatus status);
}
