package com.back.domain.play.vocabulary;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import com.back.domain.vocabulary.vocabulary.repository.VocabularyRepository;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.test.context.ActiveProfiles;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

// 저장이 다른 스레드·트랜잭션에서 일어나므로 @Transactional로 되돌리지 않고, 이 테스트가 만든 것만 직접 지운다.
@SpringBootTest
@ActiveProfiles("test")
class PlayVocabularyServiceTest {
    /** 가짜 사전에 있는 단어 */
    static final String WORD = "사과";

    @Autowired
    PlayVocabularyService service;
    @Autowired
    VocabularyService vocabularyService;
    @Autowired
    VocabularyRepository vocabularyRepository;
    @Autowired
    WordRepository wordRepository;
    @Autowired
    MemberService memberService;

    Member member;
    Set<Long> wordIdsBefore;

    @BeforeEach
    void setUp() {
        member = memberService.findByUsername("user2").get();
        wordIdsBefore = wordRepository.findAll().stream().map(Word::getId).collect(Collectors.toSet());
        assertThat(find().getTotalElements()).as("테스트 시작 전에는 단어장에 없어야 한다").isZero();
    }

    @AfterEach
    void cleanUp() {
        vocabularyRepository.deleteAll(find().getContent());
        // 저장하면서 새로 생긴 단어도 지운다. 남기면 "DB에 단어가 없을 때"를 보는 다른 테스트가 깨진다.
        wordRepository.deleteAll(wordRepository.findAll().stream().filter(w -> !wordIdsBefore.contains(w.getId())).toList());
    }

    Page<Vocabulary> find() {
        return vocabularyService.findPage(member.getId(), null, WORD, 1, 100);
    }

    /** 실제로 쓰는 비동기 경로로 저장하고 결과를 기다린다. 비어 있으면 성공 */
    Optional<String> save(long gameId, Long memberId, String word) throws Exception {
        CompletableFuture<Optional<String>> result = new CompletableFuture<>();
        service.save(gameId, memberId, word, error -> result.complete(Optional.ofNullable(error)));
        return result.get(10, TimeUnit.SECONDS);
    }

    /** 실제로 쓰는 비동기 경로로 사전 명사인지 확인하고 결과를 기다린다 */
    PlayVocabularyService.NounCheck checkNoun(long gameId, String word) throws Exception {
        CompletableFuture<PlayVocabularyService.NounCheck> result = new CompletableFuture<>();
        service.checkNoun(gameId, word, result::complete);
        return result.get(10, TimeUnit.SECONDS);
    }

    PlayVocabularyService.RandomNoun randomNoun(long gameId, char firstChar, int maxLength) throws Exception {
        CompletableFuture<PlayVocabularyService.RandomNoun> result = new CompletableFuture<>();
        service.randomNoun(gameId, firstChar, maxLength, result::complete);
        return result.get(10, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("회원은 저장되고, 같은 단어를 또 저장해도 성공이며 한 번만 남는다")
    void member() throws Exception {
        assertThat(save(1, member.getId(), WORD)).isEmpty();
        assertThat(save(1, member.getId(), WORD)).isEmpty();
        assertThat(find().getTotalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("게스트는 저장되지 않고 이유를 받는다")
    void guest() throws Exception {
        long total = vocabularyRepository.count();
        assertThat(save(1, null, WORD)).hasValueSatisfying(reason -> assertThat(reason).contains("로그인"));
        assertThat(vocabularyRepository.count()).isEqualTo(total);
    }

    @Test
    @DisplayName("사전에 없는 단어, 한글이 아닌 단어, 없는 회원은 이유를 받는다")
    void rejects() throws Exception {
        assertThat(save(1, member.getId(), "뷁뷁뷁")).hasValueSatisfying(r -> assertThat(r).contains("사전에 없는"));
        assertThat(save(1, member.getId(), "apple")).hasValueSatisfying(r -> assertThat(r).contains("사전에 없는"));
        assertThat(save(1, 999_999L, WORD)).hasValueSatisfying(r -> assertThat(r).contains("회원"));
    }

    @Test
    @DisplayName("한 게임이 분당 한도를 넘으면 막고, 다른 게임에는 영향이 없다")
    void limit() throws Exception {
        for (int i = 0; i < PlayVocabularyService.MAX_SAVES_PER_MINUTE; i++) save(2, member.getId(), "apple");
        assertThat(save(2, member.getId(), WORD)).hasValueSatisfying(r -> assertThat(r).contains("한도"));
        assertThat(save(3, member.getId(), WORD)).isEmpty();
    }

    @Test
    @DisplayName("사전에 있는 명사는 true, 사전에 없거나 한글이 아니거나 한 글자면 false")
    void noun() throws Exception {
        assertThat(checkNoun(4, WORD)).isEqualTo(new PlayVocabularyService.NounCheck(true, null));
        assertThat(checkNoun(4, " " + WORD + " ")).isEqualTo(new PlayVocabularyService.NounCheck(true, null));
        assertThat(checkNoun(4, "뷁뷁뷁")).isEqualTo(new PlayVocabularyService.NounCheck(false, null));
        assertThat(checkNoun(4, "apple")).isEqualTo(new PlayVocabularyService.NounCheck(false, null));
        assertThat(checkNoun(4, "사")).isEqualTo(new PlayVocabularyService.NounCheck(false, null));
    }

    @Test
    @DisplayName("명사 확인이 한 게임의 분당 한도를 넘으면 이유를 주고, 다른 게임과 단어장 저장에는 영향이 없다")
    void nounLimit() throws Exception {
        for (int i = 0; i < PlayVocabularyService.MAX_NOUN_CHECKS_PER_MINUTE; i++) checkNoun(5, "apple");
        assertThat(checkNoun(5, WORD).error()).contains("한도");
        assertThat(checkNoun(6, WORD).noun()).isTrue();
        assertThat(save(5, member.getId(), WORD)).isEmpty();
    }

    @Test
    @DisplayName("단어 고르기: 그 글자로 시작하는 사전 명사를 고르고, 없거나 글자 수를 넘으면 null")
    void randomNoun() throws Exception {
        assertThat(randomNoun(8, '과', 100)).isEqualTo(new PlayVocabularyService.RandomNoun("과자", null));
        assertThat(randomNoun(8, '과', 1)).isEqualTo(new PlayVocabularyService.RandomNoun(null, null));
        assertThat(randomNoun(8, '뷁', 100)).isEqualTo(new PlayVocabularyService.RandomNoun(null, null));
    }

    @Test
    @DisplayName("단어 고르기는 명사 확인과 분당 한도를 함께 쓴다")
    void randomNounLimit() throws Exception {
        for (int i = 0; i < PlayVocabularyService.MAX_NOUN_CHECKS_PER_MINUTE; i++) checkNoun(9, "apple");
        assertThat(randomNoun(9, '과', 100).error()).contains("한도");
        assertThat(randomNoun(10, '과', 100).word()).isEqualTo("과자");
    }
}
