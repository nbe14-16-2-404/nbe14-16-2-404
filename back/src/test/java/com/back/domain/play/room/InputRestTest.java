package com.back.domain.play.room;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InputRestTest {
    final InputRest rest = new InputRest();

    @Test
    @DisplayName("한꺼번에 도착한 입력은 스크립트가 조금 걸려도 이어서 받고, 돈 시간이 여유를 넘게 쌓이면 쉰다")
    void burst() {
        assertThat(rest.isResting(0)).isFalse();
        rest.add(0, 20);
        assertThat(rest.isResting(20)).isFalse();
        rest.add(20, 40);
        assertThat(rest.isResting(40)).isFalse();
        rest.add(40, 60);
        assertThat(rest.isResting(60)).isTrue(); // 60ms 를 돌아 120ms 까지 쉬어야 한다
        assertThat(rest.isResting(70)).isFalse();
    }

    @Test
    @DisplayName("느린 스크립트가 끝나면 그 시간만큼 쉰다. 쉬고 난 뒤에는 밀린 것이 남지 않는다")
    void slowScript() {
        rest.add(1000, 3000);
        assertThat(rest.isResting(3000)).isTrue();
        assertThat(rest.isResting(4949)).isTrue();
        assertThat(rest.isResting(4950)).isFalse();

        rest.add(9000, 9010);
        assertThat(rest.isResting(9010)).isFalse();
    }
}
