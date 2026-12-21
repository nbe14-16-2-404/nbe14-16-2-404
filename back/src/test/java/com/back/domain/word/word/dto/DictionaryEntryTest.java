package com.back.domain.word.word.dto;

import com.back.domain.word.word.entity.Word;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DictionaryEntry.from(Word)이 저장된 단어의 값을 빠짐없이 옮기는지 확인한다. (WORD-68)
 * 스프링 없이 객체만 만들어 확인하는 단위 테스트다.
 */
public class DictionaryEntryTest {
    @Test
    @DisplayName("from - Word의 모든 값을 사전 항목으로 옮긴다")
    void t1() {
        Word word = new Word("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "");

        DictionaryEntry entry = DictionaryEntry.from(word);

        // 필드 하나씩이 아니라 레코드 전체를 비교한다. 레코드의 equals는 모든 필드를 비교하므로,
        // from에서 한 필드라도 빠지거나 자리가 바뀌면 여기서 깨진다.
        assertThat(entry).isEqualTo(
                new DictionaryEntry("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "")
        );
    }

    @Test
    @DisplayName("from - 범주를 저장하기 전의 단어는 범주와 전문 분야가 null인 채로 옮기고, 쉬운 단어로 치지 않는다")
    void t2() {
        // 범주가 생기기 전에 저장된 단어 (사용자가 낸 단어, 오래된 캐시)
        Word word = new Word("T-1", "사과", "사과나무의 열매.", "명사");

        DictionaryEntry entry = DictionaryEntry.from(word);

        assertThat(entry.category()).isNull();
        assertThat(entry.specialty()).isNull();
        // 범주를 모르면 쉬움 난이도의 봇이 고르지 않는다. 변환하면서 범주가 엉뚱한 값으로 채워지지 않는지 확인한다.
        assertThat(entry.isEasy()).isFalse();
    }
}
