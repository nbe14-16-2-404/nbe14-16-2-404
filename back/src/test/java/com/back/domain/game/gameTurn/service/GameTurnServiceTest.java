package com.back.domain.game.gameTurn.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.dto.GameTurnDto;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.game.gameTurn.repository.GameTurnRepository;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * GameService의 턴 저장·조회 메서드와 GameTurn 엔티티 제약을 확인한다.
 * 아직 턴 API가 없어서(단어 제출 API에서 사용 예정) 서비스 단위로 검증한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class GameTurnServiceTest {
    @Autowired
    private GameService gameService;
    @Autowired
    private GameTurnRepository gameTurnRepository;
    @Autowired
    private WordRepository wordRepository;

    private Word word(String code, String name) {
        return wordRepository.save(new Word(code, name, name + "의 뜻.", "명사"));
    }

    @Test
    @DisplayName("턴을 저장하면 턴 번호가 1부터 차례로 매겨진다.")
    void t1() {
        Game game = gameService.startForGuest("guest-token-turn");

        GameTurn turn1 = gameService.addTurn(game, word("900001", "사과"), PlayerType.USER);
        GameTurn turn2 = gameService.addTurn(game, word("900002", "과자"), PlayerType.BOT);

        assertThat(turn1.getTurnNumber()).isEqualTo(1);
        assertThat(turn1.getPlayerType()).isEqualTo(PlayerType.USER);
        assertThat(turn2.getTurnNumber()).isEqualTo(2);
        assertThat(turn2.getPlayerType()).isEqualTo(PlayerType.BOT);
    }

    @Test
    @DisplayName("턴 번호는 대전마다 따로 센다.")
    void t2() {
        Game game1 = gameService.startForGuest("guest-token-turn-1");
        Game game2 = gameService.startForGuest("guest-token-turn-2");
        Word apple = word("900001", "사과");

        gameService.addTurn(game1, apple, PlayerType.USER);
        gameService.addTurn(game1, word("900002", "과자"), PlayerType.BOT);
        GameTurn otherGameTurn = gameService.addTurn(game2, apple, PlayerType.USER);

        assertThat(otherGameTurn.getTurnNumber()).isEqualTo(1);
    }

    @Test
    @DisplayName("턴 목록은 턴 번호 오름차순이고, 마지막 턴을 따로 찾을 수 있다.")
    void t3() {
        Game game = gameService.startForGuest("guest-token-turn");
        gameService.addTurn(game, word("900001", "사과"), PlayerType.USER);
        gameService.addTurn(game, word("900002", "과자"), PlayerType.BOT);
        gameService.addTurn(game, word("900003", "자두"), PlayerType.USER);

        List<GameTurn> turns = gameService.findTurns(game);

        assertThat(turns)
                .extracting(GameTurn::getTurnNumber)
                .containsExactly(1, 2, 3);
        assertThat(gameService.findLastTurn(game))
                .get()
                .extracting(turn -> turn.getWord().getName())
                .isEqualTo("자두");
    }

    @Test
    @DisplayName("턴이 없는 대전의 마지막 턴은 비어 있다.")
    void t4() {
        Game game = gameService.startForGuest("guest-token-turn");

        assertThat(gameService.findLastTurn(game)).isEmpty();
        assertThat(gameService.findTurns(game)).isEmpty();
    }

    @Test
    @DisplayName("이 대전에서 이미 쓴 단어인지 확인한다.")
    void t5() {
        Game game = gameService.startForGuest("guest-token-turn");
        Word apple = word("900001", "사과");
        Word snack = word("900002", "과자");

        gameService.addTurn(game, apple, PlayerType.USER);

        assertThat(gameService.isWordUsed(game, apple)).isTrue();
        assertThat(gameService.isWordUsed(game, snack)).isFalse();
    }

    @Test
    @DisplayName("한 대전에서 같은 단어를 addTurn으로 두 번 저장하면 유니크 제약에 걸린다.")
    void t6() {
        Game game = gameService.startForGuest("guest-token-turn");
        Word apple = word("900001", "사과");

        gameService.addTurn(game, apple, PlayerType.USER);
        gameTurnRepository.flush();

        // 단어 제출 API가 이 예외를 잡아 400-3으로 바꾼 예정이다.
        assertThatThrownBy(() -> {
            gameService.addTurn(game, apple, PlayerType.BOT);
            gameTurnRepository.flush();
        }).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("한 대전에서 같은 턴 번호를 두 번 저장하면 유니크 제약에 걸린다.")
    void t8() {
        Game game = gameService.startForGuest("guest-token-turn");
        Word apple = word("900001", "사과");
        Word snack = word("900002", "과자");

        gameTurnRepository.saveAndFlush(new GameTurn(game, apple, 1, PlayerType.USER));

        // 동시 요청으로 두 턴이 같은 번호를 받은 상황을 흉내 낸다.
        assertThatThrownBy(() -> gameTurnRepository.saveAndFlush(new GameTurn(game, snack, 1, PlayerType.BOT)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("GameTurnDto는 명세대로 turnNumber, playerType, word를 담는다.")
    void t7() {
        Game game = gameService.startForGuest("guest-token-turn");
        GameTurn turn = gameService.addTurn(game, word("900001", "사과"), PlayerType.USER);

        GameTurnDto dto = new GameTurnDto(turn);

        assertThat(dto.turnNumber()).isEqualTo(1);
        assertThat(dto.playerType()).isEqualTo(PlayerType.USER);
        assertThat(dto.word().id()).isEqualTo(turn.getWord().getId());
        assertThat(dto.word().name()).isEqualTo("사과");
    }
}
