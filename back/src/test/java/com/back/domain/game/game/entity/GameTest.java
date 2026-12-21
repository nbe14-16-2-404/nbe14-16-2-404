package com.back.domain.game.game.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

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

    @Test
    @DisplayName("제한 시간 - 대전을 만든 순간 첫 턴의 시간이 시작되어 20초(20000ms)가 남는다")
    void t4() {
        Game game = Game.ofGuest("guest-token");

        assertThat(game.getRemainingMillis(game.getTurnStartedAt())).isEqualTo(20_000L);
    }

    @Test
    @DisplayName("제한 시간 - 남은 시간은 밀리초 그대로이고(올림하지 않음), 시간이 지나면 0이다")
    void t5() {
        Game game = Game.ofGuest("guest-token");
        LocalDateTime start = game.getTurnStartedAt();

        // 0.8초 지남 → 19.2초 남음. 초로 올림하면 화면 마감이 서버보다 늦어지므로 밀리초 그대로 준다.
        assertThat(game.getRemainingMillis(start.plusNanos(800_000_000))).isEqualTo(19_200L);
        assertThat(game.getRemainingMillis(start.plusSeconds(19).plusNanos(500_000_000))).isEqualTo(500L);
        assertThat(game.getRemainingMillis(start.plusSeconds(20))).isEqualTo(0L);
        assertThat(game.getRemainingMillis(start.plusSeconds(30))).isEqualTo(0L);
    }

    @Test
    @DisplayName("제한 시간 - 20초부터 시간 초과지만, 단어 제출은 여유 시간 2초까지 받는다")
    void t6() {
        Game game = Game.ofGuest("guest-token");
        LocalDateTime start = game.getTurnStartedAt();

        assertThat(game.isTurnTimeOver(start.plusSeconds(19))).isFalse();
        assertThat(game.isTurnTimeOver(start.plusSeconds(20))).isTrue();

        assertThat(game.isTooLateToSubmit(start.plusSeconds(21))).isFalse();
        assertThat(game.isTooLateToSubmit(start.plusSeconds(22))).isFalse();
        assertThat(game.isTooLateToSubmit(start.plusSeconds(22).plusNanos(1))).isTrue();
    }

    @Test
    @DisplayName("제한 시간 - 턴 시작 시각이 없는 대전(칸이 생기기 전의 대전)은 대전 시작 시각부터 잰다")
    void t7() {
        Game game = Game.ofGuest("guest-token");
        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 21, 12, 0);
        ReflectionTestUtils.setField(game, "turnStartedAt", null);
        ReflectionTestUtils.setField(game, "createdAt", createdAt);

        assertThat(game.getTurnStartedAt()).isEqualTo(createdAt);
        assertThat(game.getRemainingMillis(createdAt.plusSeconds(5))).isEqualTo(15_000L);
    }

    @Test
    @DisplayName("제한 시간 - 끝난 대전은 남은 시간이 없다(null)")
    void t8() {
        Game game = Game.ofGuest("guest-token");
        game.finish(GameResult.LOSE, GameEndReason.SURRENDER);

        assertThat(game.getRemainingMillis(LocalDateTime.now())).isNull();
    }

    @Test
    @DisplayName("제한 시간 - restartTurn을 부르면 시간을 처음부터 다시 잰다")
    void t9() {
        Game game = Game.ofGuest("guest-token");
        ReflectionTestUtils.setField(game, "turnStartedAt", LocalDateTime.now().minusSeconds(15));

        game.restartTurn();

        assertThat(game.getRemainingMillis(LocalDateTime.now())).isBetween(19_000L, 20_000L);
    }
}
