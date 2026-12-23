package com.back.domain.word.word.service;

import com.back.domain.game.game.entity.GameDifficulty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 쉬움 봇이 언제 포기하는지 확인한다.
 * 확률을 0이나 1로 고정해서 무작위 때문에 결과가 달라지지 않게 한다. 스프링을 띄우지 않아 빠르다.
 */
class BotGiveUpPolicyTest {
    private final BotGiveUpPolicy always = new BotGiveUpPolicy(1);
    private final BotGiveUpPolicy never = new BotGiveUpPolicy(0);

    @Test
    @DisplayName("쉬움 봇은 세 단어를 내기 전에는 포기하지 않고, 세 단어를 낸 뒤부터 포기할 수 있다.")
    void t1() {
        assertThat(always.shouldGiveUp(GameDifficulty.EASY, 2)).isFalse();
        assertThat(always.shouldGiveUp(GameDifficulty.EASY, 3)).isTrue();
    }

    @Test
    @DisplayName("어려움이거나 난이도가 없는 대전에서는 포기하지 않는다.")
    void t2() {
        assertThat(always.shouldGiveUp(GameDifficulty.HARD, 10)).isFalse();
        assertThat(always.shouldGiveUp(null, 10)).isFalse();
    }

    @Test
    @DisplayName("확률이 0이면 포기하지 않는다.")
    void t3() {
        assertThat(never.shouldGiveUp(GameDifficulty.EASY, 10)).isFalse();
    }

    @Test
    @DisplayName("확률이 0~1을 벗어나면 만들 수 없다.")
    void t4() {
        assertThatThrownBy(() -> new BotGiveUpPolicy(10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BotGiveUpPolicy(-0.1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BotGiveUpPolicy(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
    }
}
