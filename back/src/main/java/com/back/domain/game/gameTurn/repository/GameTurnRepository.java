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

    // 이 대전에서 이미 쓴 글자인지. Word 엔티티가 아니라 글자(name)로 비교해서 동음이의어도 중복으로 본다.
    // Word_Name의 밑줄은 연관된 Word 엔티티의 name 필드로 들어간다는 뜻이다. 조인 쿼리 한 번으로 끝난다.
    boolean existsByGameAndWord_Name(Game game, String name);

    long countByGame(Game game);
}
