package com.back.domain.play.room;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RoomTest {
    @Test
    @DisplayName("글자를 자를 때 끝에 걸린 이모지를 반쪽만 남기지 않는다")
    void clip() {
        assertThat(Room.clip("가나다", 2)).isEqualTo("가나");
        assertThat(Room.clip("가나", 2)).isEqualTo("가나");
        assertThat(Room.clip("가🍎나", 2)).isEqualTo("가");
        assertThat(Room.clip("가🍎나", 3)).isEqualTo("가🍎");
        assertThat(Room.clip(null, 2)).isEmpty();
    }
}
