package com.back.domain.game.game.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class GameTest {
    @Test
    @DisplayName("난이도 - 난이도 없이 만들면 어려움이다")
    void t1() {
        assertThat(Game.ofGuest("guest-token").getDifficulty()).isEqualTo(GameDifficulty.HARD);
    }

    @Test
    @DisplayName("난이도 - 만들 때 준 난이도를 돌려준다")
    void t2() {
        assertThat(Game.ofGuest("guest-token", GameDifficulty.EASY).getDifficulty()).isEqualTo(GameDifficulty.EASY);
    }

    @Test
    @DisplayName("난이도 - 난이도가 생기기 전의 대전(DB 값이 null)은 어려움으로 본다")
    void t3() {
        Game game = Game.ofGuest("guest-token");
        // 난이도 열이 생기기 전에 저장된 행을 읽은 상태를 만든다.
        ReflectionTestUtils.setField(game, "difficulty", null);

        assertThat(game.getDifficulty()).isEqualTo(GameDifficulty.HARD);
    }
}
