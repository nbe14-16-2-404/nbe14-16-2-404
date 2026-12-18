package com.back.domain.word.word.repository;

import com.back.domain.word.word.entity.Word;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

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
}
