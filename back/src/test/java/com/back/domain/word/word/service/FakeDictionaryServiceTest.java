package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 가짜 사전의 조회 동작을 확인한다.
 * DB도 스프링도 필요 없는 로직이라, 스프링을 띄우지 않고 객체를 직접 만들어 빠르게 검사한다.
 */
public class FakeDictionaryServiceTest {
    private final DictionaryService dictionaryService = new FakeDictionaryService();

    @Test
    @DisplayName("목록에 있는 명사를 찾으면 사전 항목을 돌려준다.")
    void t1() {
        Optional<DictionaryEntry> entry = dictionaryService.findNoun("사과");

        assertThat(entry).isPresent();
        assertThat(entry.get().name()).isEqualTo("사과");
        assertThat(entry.get().partOfSpeech()).isEqualTo("명사");
        assertThat(entry.get().dictionaryCode()).startsWith("FAKE-");
        assertThat(entry.get().meaning()).isNotBlank();
    }

    @Test
    @DisplayName("목록에 없는 단어는 빈 Optional을 돌려준다.")
    void t2() {
        assertThat(dictionaryService.findNoun("없는단어")).isEmpty();
    }

    @Test
    @DisplayName("명사가 아닌 단어는 빈 Optional을 돌려준다.")
    void t3() {
        assertThat(dictionaryService.findNoun("먹다")).isEmpty();
    }

    @Test
    @DisplayName("null을 넣어도 예외 없이 빈 Optional을 돌려준다.")
    void t4() {
        assertThat(dictionaryService.findNoun(null)).isEmpty();
    }

    @Test
    @DisplayName("끝 글자로 시작하는 다음 단어가 있어서 여러 턴을 이어 갈 수 있다.")
    void t5() {
        // 사과 → 과자 → 자전거 → 거미: 봇과 주고받는 테스트를 쓸 때 이 연결에 기댄다.
        assertThat(dictionaryService.findNoun("과자")).isPresent();
        assertThat(dictionaryService.findNoun("자전거")).isPresent();
        assertThat(dictionaryService.findNoun("거미")).isPresent();
    }
}
