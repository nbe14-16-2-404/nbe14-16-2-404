package com.back.standard.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChosungTest {
    @Test
    @DisplayName("한글 음절을 초성으로 바꾼다. 사과 → ㅅㄱ")
    void t1() {
        assertThat(Chosung.extract("사과")).isEqualTo("ㅅㄱ");
        assertThat(Chosung.extract("값")).isEqualTo("ㄱ");
    }

    @Test
    @DisplayName("초성 19개를 모두 구분한다. 첫 글자(가)와 마지막 글자(힣)도 포함")
    void t2() {
        assertThat(Chosung.extract("가까나다따라마바빠사싸아자짜차카타파하힣"))
                .isEqualTo("ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎㅎ");
    }

    @Test
    @DisplayName("한글 음절이 아니면 그대로 둔다")
    void t3() {
        assertThat(Chosung.extract("ㄱㅏ A1 사")).isEqualTo("ㄱㅏ A1 ㅅ");
        assertThat(Chosung.extract("")).isEmpty();
    }
}
