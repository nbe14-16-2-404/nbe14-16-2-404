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
    @DisplayName("첫 번째 사슬의 단어가 모두 있고, 앞 단어의 끝 글자와 다음 단어의 첫 글자가 같다.")
    void t5() {
        // 봇과 주고받는 테스트(WORD-38)가 이 사슬에 기댄다. 단어를 빼거나 바꿔서 사슬이 끊기면 여기서 드러난다.
        String[] chain = {"사과", "과자", "자전거", "거미", "미소", "소나무", "무지개", "개나리", "리본",
                "본보기", "기차", "차표", "표지", "지구", "구름"};

        for (int i = 0; i < chain.length; i++) {
            assertThat(dictionaryService.findNoun(chain[i])).as(chain[i]).isPresent();

            if (i > 0) {
                String prev = chain[i - 1];
                assertThat(chain[i]).as("%s 다음 단어", prev).startsWith(prev.substring(prev.length() - 1));
            }
        }
    }

    @Test
    @DisplayName("앞뒤 공백이 있는 입력은 다듬지 않고 그대로 찾으므로 빈 Optional을 돌려준다.")
    void t6() {
        // 입력 정리는 호출하는 쪽의 책임이라는 DictionaryService의 계약을 고정한다.
        assertThat(dictionaryService.findNoun(" 사과")).isEmpty();
    }

    @Test
    @DisplayName("주어진 글자로 시작하는 명사를 모두 돌려준다.")
    void t7() {
        // "자"로 시작하는 단어는 1번 사슬의 "자전거"와 2번 사슬의 "자리" 두 개다.
        assertThat(dictionaryService.findNounsStartingWith('자'))
                .extracting(DictionaryEntry::name)
                .containsExactlyInAnyOrder("자전거", "자리");
    }

    @Test
    @DisplayName("주어진 글자로 시작하는 명사가 없으면 null이 아니라 빈 리스트를 돌려준다.")
    void t8() {
        // "구름", "이름"이 막다른 단어라는 것이 이 가정에 달려 있다.
        assertThat(dictionaryService.findNounsStartingWith('름')).isEmpty();
    }

}
