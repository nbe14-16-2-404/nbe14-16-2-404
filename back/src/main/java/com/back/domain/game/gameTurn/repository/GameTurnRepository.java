package com.back.domain.game.gameTurn.repository;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.word.word.entity.Word;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface GameTurnRepository extends JpaRepository<GameTurn, Long> {
    // 지금까지의 턴 (turnNumber 오름차순)
    // 턴의 word는 지연 로딩(LAZY)이라, 응답(GameTurnDto)을 만들며 단어를 읽으면 턴 수만큼 단어 조회가 더 나간다(N+1).
    // 대전 응답은 항상 단어까지 쓰므로, 턴을 가져올 때 단어도 조인해서 쿼리 한 번으로 함께 가져온다.
    @EntityGraph(attributePaths = "word")
    List<GameTurn> findByGameOrderByTurnNumberAsc(Game game);

    // 마지막 턴 (다음 단어의 첫 글자 규칙 검사용)
    Optional<GameTurn> findTopByGameOrderByTurnNumberDesc(Game game);

    // 이 대전에서 이미 쓴 단어인지 (중복 단어 규칙 검사용)
    boolean existsByGameAndWord(Game game, Word word);

    // 이 대전에서 이미 쓴 글자인지. Word 엔티티가 아니라 글자(name)로 비교해서 동음이의어도 중복으로 본다.
    // Word_Name의 밑줄은 연관된 Word 엔티티의 name 필드로 들어간다는 뜻이다. 조인 쿼리 한 번으로 끝난다.
    boolean existsByGameAndWord_Name(Game game, String name);

    long countByGame(Game game);

    // 이 대전에서 쓴 단어의 글자(name)만 한 번에 가져온다. (봇의 후보에서 쓴 단어를 뺄 때 쓴다)
    // 턴을 가져와 getWord().getName()을 돌리면 턴마다 Word를 따로 조회(N+1)하므로, 조인 쿼리 한 번으로 이름만 뽑는다.
    @Query("select t.word.name from GameTurn t where t.game = :game")
    List<String> findWordNamesByGame(@Param("game") Game game);
}
