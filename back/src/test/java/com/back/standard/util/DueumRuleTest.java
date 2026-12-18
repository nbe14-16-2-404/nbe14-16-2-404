package com.back.standard.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

public class DueumRuleTest {
    @ParameterizedTest(name = "{0} → {0}, {1}")
    @CsvSource({
            "력, 역", "류, 유", "리, 이", "례, 예", "료, 요", "랴, 야",
            "량, 양", "률, 율", "림, 임"
    })
    @DisplayName("ㄹ + ㅑ·ㅕ·ㅖ·ㅛ·ㅠ·ㅣ는 ㅇ으로 바꾼 글자도 허용한다 (받침 유지)")
    void t1(char lastChar, char converted) {
        assertThat(DueumRule.allowedFirstChars(lastChar)).containsExactly(lastChar, converted);
    }

    @ParameterizedTest(name = "{0} → {0}, {1}")
    @CsvSource({
            "라, 나", "래, 내", "로, 노", "뢰, 뇌", "루, 누", "르, 느",
            "락, 낙", "론, 논", "릉, 능"
    })
    @DisplayName("ㄹ + 그 외 모음은 ㄴ으로 바꾼 글자도 허용한다 (받침 유지)")
    void t2(char lastChar, char converted) {
        assertThat(DueumRule.allowedFirstChars(lastChar)).containsExactly(lastChar, converted);
    }

    @ParameterizedTest(name = "{0} → {0}, {1}")
    @CsvSource({
            "녀, 여", "뇨, 요", "뉴, 유", "니, 이", "녜, 예",
            "년, 연", "닉, 익"
    })
    @DisplayName("ㄴ + ㅕ·ㅖ·ㅛ·ㅠ·ㅣ는 ㅇ으로 바꾼 글자도 허용한다 (받침 유지)")
    void t3(char lastChar, char converted) {
        assertThat(DueumRule.allowedFirstChars(lastChar)).containsExactly(lastChar, converted);
    }

    @ParameterizedTest(name = "{0} → {0}")
    @CsvSource({"사", "나", "냐", "노", "아", "역", "기"})
    @DisplayName("두음법칙 대상이 아니면 원래 글자만 허용한다")
    void t4(char lastChar) {
        assertThat(DueumRule.allowedFirstChars(lastChar)).containsExactly(lastChar);
    }

    @ParameterizedTest(name = "{0} → {0}")
    @CsvSource({"a", "1", "ㄹ", "ㅕ"})
    @DisplayName("완성된 한글 음절이 아니면 원래 글자만 허용한다")
    void t5(char lastChar) {
        assertThat(DueumRule.allowedFirstChars(lastChar)).containsExactly(lastChar);
    }

    @Test
    @DisplayName("canFollow: 끝 글자와 같거나 두음법칙을 적용한 글자로 시작하면 이을 수 있다")
    void t6() {
        assertThat(DueumRule.canFollow('력', '력')).isTrue();
        assertThat(DueumRule.canFollow('력', '역')).isTrue();
        assertThat(DueumRule.canFollow('라', '나')).isTrue();
        assertThat(DueumRule.canFollow('녀', '여')).isTrue();
        assertThat(DueumRule.canFollow('사', '사')).isTrue();
    }

    @Test
    @DisplayName("canFollow: 두음법칙은 끝 글자 → 첫 글자 방향으로만 적용한다")
    void t7() {
        // "역"으로 끝났을 때 "력"으로 시작하는 건 허용하지 않는다.
        assertThat(DueumRule.canFollow('역', '력')).isFalse();
        // ㄹ → ㄴ → ㅇ 처럼 두 번 바꾸지 않는다. ("리"는 "이"만 허용, "니"는 아님)
        assertThat(DueumRule.canFollow('리', '니')).isFalse();
        assertThat(DueumRule.canFollow('사', '자')).isFalse();
    }
}
