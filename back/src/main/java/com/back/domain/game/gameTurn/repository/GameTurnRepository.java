package com.back.domain.game.gameTurn.repository;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.word.word.entity.Word;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GameTurnRepository extends JpaRepository<GameTurn, Long> {
    // 지금까지의 턴 (turnNumber 오름차순)
    List<GameTurn> findByGameOrderByTurnNumberAsc(Game game);

    // 마지막 턴 (다음 단어의 첫 글자 규칙 검사용)
    Optional<GameTurn> findTopByGameOrderByTurnNumberDesc(Game game);

    // 이 대전에서 이미 쓴 단어인지 (중복 단어 규칙 검사용)
    boolean existsByGameAndWord(Game game, Word word);

    long countByGame(Game game);
}
