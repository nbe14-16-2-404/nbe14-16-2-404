package com.back.domain.word.word.repository;

import com.back.domain.word.word.entity.Word;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Word 엔티티의 컬럼 정의(유니크, 첫·끝 글자 계산)가 실제 DB에서 동작하는지 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional // 테스트가 끝나면 롤백해서 다른 테스트에 데이터가 남지 않게 한다
public class WordRepositoryTest {
    @Autowired
    private WordRepository wordRepository;

    @Test
    @DisplayName("단어를 저장하면 첫 글자와 끝 글자가 name에서 계산된다.")
    void t1() {
        Word word = wordRepository.save(new Word("100001", "사과", "사과나무의 열매.", "명사"));

        assertThat(word.getId()).isPositive();
        assertThat(word.getFirstChar()).isEqualTo("사");
        assertThat(word.getLastChar()).isEqualTo("과");
    }

    @Test
    @DisplayName("dictionaryCode로 단어를 찾는다.")
    void t2() {
        wordRepository.save(new Word("100001", "사과", "사과나무의 열매.", "명사"));

        assertThat(wordRepository.findByDictionaryCode("100001"))
                .get()
                .extracting(Word::getName)
                .isEqualTo("사과");
        assertThat(wordRepository.findByDictionaryCode("999999")).isEmpty();
    }

    @Test
    @DisplayName("같은 dictionaryCode로 두 번 저장하면 유니크 제약에 걸린다.")
    void t3() {
        wordRepository.saveAndFlush(new Word("100001", "사과", "사과나무의 열매.", "명사"));

        // saveAndFlush: 트랜잭션이 끝나기 전에 INSERT를 바로 보내야 제약 위반이 이 줄에서 드러난다
        assertThatThrownBy(() -> wordRepository.saveAndFlush(new Word("100001", "사과", "잘못을 빎.", "명사")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("글자가 같은 단어(동음이의어)는 dictionaryCode가 다르면 따로 저장된다.")
    void t4() {
        wordRepository.saveAndFlush(new Word("100001", "사과", "사과나무의 열매.", "명사"));
        wordRepository.saveAndFlush(new Word("100002", "사과", "자기의 잘못을 인정하고 용서를 빎.", "명사"));

        assertThat(wordRepository.findByDictionaryCode("100002")).isPresent();
    }

    @Test
    @DisplayName("255자를 넘는 뜻풀이도 저장된다.")
    void t5() {
        String longMeaning = "가".repeat(1000);

        Word word = wordRepository.saveAndFlush(new Word("100003", "나무", longMeaning, "명사"));

        assertThat(word.getMeaning()).hasSize(1000);
    }

    @Test
    @DisplayName("name이 비어 있으면 단어를 만들 수 없다.")
    void t6() {
        assertThatThrownBy(() -> new Word("100004", " ", "뜻", "명사"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Word("100004", null, "뜻", "명사"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("dictionaryCode, meaning, partOfSpeech가 null이면 단어를 만들 수 없다.")
    void t7() {
        // DB까지 가지 않고 생성자에서 바로 실패해야 한다. 그래서 save 없이 new만 호출한다.
        assertThatThrownBy(() -> new Word(null, "사과", "뜻", "명사"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Word("100005", "사과", null, "명사"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Word("100005", "사과", "뜻", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("끝 글자를 많이 나온 순으로 찾는다.")
    void t8() {
        wordRepository.save(new Word("200001", "사과", "뜻", "명사"));
        wordRepository.save(new Word("200002", "보석", "뜻", "명사"));
        wordRepository.save(new Word("200003", "출석", "뜻", "명사"));

        // containsSubsequence: 사이에 다른 값이 있어도 순서대로 포함되어 있는지만 확인한다. db에 다른 단어가 남아 있어도 덜 흔들린다.
        assertThat(wordRepository.findLastCharsOrderByFrequency())
                .containsSubsequence("석", "과");
    }

    @Test
    @DisplayName("범주를 아는 단어가 기준 개수 이상인 첫 글자만 찾는다.")
    void t9() {
        // 석: 범주를 아는 단어 2개 -> 포함
        wordRepository.save(new Word("200001", "석유", "뜻", "명사", "일반어", ""));
        wordRepository.save(new Word("200002", "석탑", "뜻", "명사", "일반어", ""));

        // 과: 범주를 아는 단어 1개 -> 기준(2개) 보다 적어서 빠짐
        wordRepository.save(new Word("200003", "과일", "뜻", "명사", "일반어", ""));

        // 나: 2개지만 범주가 null -> 빠짐 (인자 4개짜리 생성자는 범주를 null 로 둔다)
        wordRepository.save(new Word("200004", "나무", "뜻", "명사"));
        wordRepository.save(new Word("200005", "나비", "뜻", "명사"));

        // 기준은 30 대신 2를 넣어 단어를 조금만 만든다
        List<String> firstChars = wordRepository.findFirstCharsWithEnoughWords(2);

        // 쿼리에 정렬이 없으므로 순서는 보지 않는다
        assertThat(firstChars)
                .contains("석")
                .doesNotContain("과", "나");
    }
}
