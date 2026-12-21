package com.back.domain.game.game.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 대전 종료(finish)는 API가 아니라 단어 제출 API에서 호출하므로 서비스 단위로 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class GameServiceTest {
    @Autowired
    private GameService gameService;

    @Test
    @DisplayName("봇이 단어를 잇지 못하면 사용자 승리(NO_WORD)로 끝낼 수 있다.")
    void t1() {
        Game game = gameService.startForGuest("guest-token-finish");

        gameService.finish(game, GameResult.WIN, GameEndReason.NO_WORD);

        assertThat(game.isFinished()).isTrue();
        assertThat(game.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
        assertThat(game.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
        assertThat(game.getEndedAt()).isNotNull();
    }

    @Test
    @DisplayName("이미 끝난 대전을 다시 끝내면 400-6")
    void t2() {
        Game game = gameService.startForGuest("guest-token-finish");
        gameService.finish(game, GameResult.WIN, GameEndReason.NO_WORD);

        assertThatThrownBy(() -> gameService.surrender(game))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("400-6");
        assertThat(game.getResult()).isEqualTo(GameResult.WIN);
    }
}
