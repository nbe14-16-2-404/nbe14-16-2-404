package com.back.domain.play.vocabulary;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.service.WordService;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 사전이 느리거나 고장 났을 때. 실제 사전으로는 만들 수 없는 상황이라 가짜 서비스를 쓴다. */
@Timeout(30)
class PlayVocabularyFailureTest {
    static final int CALLS_PER_DAY = 3;

    MemberService memberService = mock(MemberService.class);
    WordService wordService = mock(WordService.class);
    VocabularyService vocabularyService = mock(VocabularyService.class);
    PlayVocabularyService service = new PlayVocabularyService(memberService, wordService, vocabularyService, CALLS_PER_DAY);
    CountDownLatch dictionary = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        when(memberService.findById(anyLong())).thenReturn(Optional.of(mock(Member.class)));
        when(wordService.findNoun("사과")).thenReturn(Optional.of(mock(Word.class)));
        when(wordService.findNoun("느림")).thenAnswer(call -> {
            dictionary.await();
            return Optional.empty();
        });
    }

    @AfterEach
    void tearDown() {
        dictionary.countDown();
        service.shutdown(Duration.ofSeconds(1));
    }

    CompletableFuture<Optional<String>> save(long gameId, Long memberId, String word) {
        CompletableFuture<Optional<String>> result = new CompletableFuture<>();
        service.save(gameId, memberId, word, error -> result.complete(Optional.ofNullable(error)));
        return result;
    }

    static Optional<String> get(CompletableFuture<Optional<String>> result) throws Exception {
        return result.get(3, TimeUnit.SECONDS);
    }

    PlayVocabularyService.RandomNoun randomNoun(long gameId, char firstChar) throws Exception {
        CompletableFuture<PlayVocabularyService.RandomNoun> result = new CompletableFuture<>();
        service.randomNoun(gameId, firstChar, 100, result::complete);
        return result.get(3, TimeUnit.SECONDS);
    }

    static DictionaryEntry entry(String name) {
        return new DictionaryEntry("code-" + name, name, "뜻", "명사", null, null);
    }

    PlayVocabularyService.NounCheck checkNoun(long gameId, String word) throws Exception {
        CompletableFuture<PlayVocabularyService.NounCheck> result = new CompletableFuture<>();
        service.checkNoun(gameId, word, result::complete);
        return result.get(3, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("한 게임의 사전 조회가 멈춰 있어도 다른 게임의 저장과 게스트 거절은 기다리지 않는다")
    void slowGame() throws Exception {
        for (int i = 0; i < 5; i++) save(1, 1L, "느림");

        assertThat(get(save(1, null, "사과")).orElseThrow()).contains("로그인");
        assertThat(get(save(2, 1L, "사과"))).isEmpty();
    }

    @Test
    @DisplayName("같은 게임의 저장은 부른 순서대로 끝난다")
    void order() throws Exception {
        List<String> finished = new ArrayList<>();
        service.save(1, 1L, "느림", error -> finished.add("느림"));
        CompletableFuture<Optional<String>> last = save(1, 1L, "사과");
        dictionary.countDown();

        assertThat(get(last)).isEmpty();
        assertThat(finished).containsExactly("느림");
    }

    @Test
    @DisplayName("사전 장애(503-1)와 예상 밖 예외도 이유를 돌려주고, 다음 저장은 계속된다")
    void failures() throws Exception {
        when(wordService.findNoun("장애")).thenThrow(new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다"));
        when(wordService.findNoun("오류")).thenThrow(new IllegalStateException("비밀 정보"));

        assertThat(get(save(1, 1L, "장애"))).contains("사전 서비스에 연결할 수 없습니다");
        assertThat(get(save(1, 1L, "오류"))).contains("단어장에 저장하지 못했습니다");
        assertThat(get(save(1, 1L, "사과"))).isEmpty();
    }

    @Test
    @DisplayName("사전에 없던 단어를 또 저장하면 사전을 다시 부르지 않는다. 한글이 아니면 아예 부르지 않는다")
    void unknownWord() throws Exception {
        for (int i = 0; i < 5; i++) assertThat(get(save(i, 1L, "뷁뷁")).orElseThrow()).contains("사전에 없는");
        verify(wordService, times(1)).findNoun("뷁뷁");

        assertThat(get(save(1, 1L, "apple")).orElseThrow()).contains("사전에 없는");
        verify(wordService, times(1)).findNoun(anyString());
    }

    @Test
    @DisplayName("모든 게임을 합쳐 하루 한도만큼만 사전을 부르고, 넘어도 DB에 있는 단어는 저장된다")
    void dailyLimit() throws Exception {
        for (int i = 0; i < CALLS_PER_DAY; i++) assertThat(get(save(i, 1L, "사과"))).isEmpty();
        assertThat(get(save(99, 1L, "사과")).orElseThrow()).contains("오늘은");

        when(wordService.findSaved("과자")).thenReturn(Optional.of(mock(Word.class)));
        assertThat(get(save(99, 1L, "과자"))).isEmpty();
        verify(wordService, times(CALLS_PER_DAY)).findNoun(anyString());
    }

    @Test
    @DisplayName("서버를 내릴 때 정한 시간까지만 기다리고, 끝내지 못한 저장과 그 뒤의 저장은 실패로 알린다")
    void shutdown() throws Exception {
        List<CompletableFuture<Optional<String>>> waiting = List.of(save(1, 1L, "느림"), save(1, 1L, "사과"), save(2, 1L, "느림"));

        CompletableFuture<Void> closed = CompletableFuture.runAsync(() -> service.shutdown(Duration.ofMillis(200)));
        closed.get(3, TimeUnit.SECONDS);

        for (var result : waiting) assertThat(get(result)).isPresent();
        assertThat(get(save(3, 1L, "사과"))).isPresent();
    }

    @Test
    @DisplayName("서버를 내릴 때 금방 끝나는 저장은 기다려서 끝낸다")
    void shutdownWaits() throws Exception {
        CompletableFuture<Optional<String>> slow = save(1, 1L, "느림");
        CompletableFuture<Optional<String>> next = save(1, 1L, "사과");
        CompletableFuture.delayedExecutor(200, TimeUnit.MILLISECONDS).execute(dictionary::countDown);

        service.shutdown(Duration.ofSeconds(5));

        assertThat(get(slow).orElseThrow()).contains("사전에 없는");
        assertThat(get(next)).isEmpty();
    }

    @Test
    @DisplayName("명사 확인: DB에 있으면 사전을 부르지 않고, 사전에 없던 단어는 다시 묻지 않는다")
    void nounCache() throws Exception {
        when(wordService.findSaved("과자")).thenReturn(Optional.of(mock(Word.class)));
        assertThat(checkNoun(1, "과자").noun()).isTrue();
        verify(wordService, times(0)).findNoun(anyString());

        for (int i = 0; i < 3; i++) assertThat(checkNoun(1, "뷁뷁").noun()).isFalse();
        verify(wordService, times(1)).findNoun("뷁뷁");
    }

    @Test
    @DisplayName("명사 확인: 사전 장애, 예상 밖 예외, 하루 한도는 false 가 아니라 이유로 알린다")
    void nounFailures() throws Exception {
        when(wordService.findNoun("장애")).thenThrow(new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다"));
        when(wordService.findNoun("오류")).thenThrow(new IllegalStateException("비밀 정보"));

        assertThat(checkNoun(1, "장애").error()).isEqualTo("사전 서비스에 연결할 수 없습니다");
        assertThat(checkNoun(1, "오류").error()).isEqualTo("사전을 확인하지 못했습니다");

        // 위에서 두 번 불렀으므로 한 번 더 부르면 하루 한도(3)를 다 쓴다
        assertThat(checkNoun(1, "사과")).isEqualTo(new PlayVocabularyService.NounCheck(true, null));
        assertThat(checkNoun(1, "새말").error()).contains("오늘은");
    }

    @Test
    @DisplayName("명사 확인: 사전이 멈춰 있어도 다른 확인은 기다리지 않고, 서버를 내린 뒤에는 실패로 알린다")
    void nounSlowAndShutdown() throws Exception {
        CompletableFuture<PlayVocabularyService.NounCheck> slow = new CompletableFuture<>();
        service.checkNoun(1, "느림", slow::complete);
        assertThat(checkNoun(1, "사과").noun()).isTrue();
        assertThat(slow).isNotDone();

        service.shutdown(Duration.ofMillis(100));
        assertThat(checkNoun(2, "사과").error()).isEqualTo("사전을 확인하지 못했습니다");
    }

    @Test
    @DisplayName("처음 나온 같은 단어를 동시에 확인해도 사전은 한 번만 부르고, 모두 같은 결과를 받는다")
    void sameNewWordAtOnce() throws Exception {
        List<CompletableFuture<PlayVocabularyService.NounCheck>> checks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            CompletableFuture<PlayVocabularyService.NounCheck> result = new CompletableFuture<>();
            service.checkNoun(i, "느림", result::complete);
            checks.add(result);
        }
        verify(wordService, timeout(1000).times(1)).findNoun("느림");
        dictionary.countDown();

        for (var result : checks) assertThat(result.get(3, TimeUnit.SECONDS)).isEqualTo(new PlayVocabularyService.NounCheck(false, null));
        verify(wordService, times(1)).findNoun("느림");
    }

    @Test
    @DisplayName("사전은 동시에 2개까지만 부르고, 끝나면 기다리던 조회가 이어서 부른다")
    void dictionaryPermits() throws Exception {
        AtomicInteger asking = new AtomicInteger();
        CountDownLatch release = new CountDownLatch(1);
        for (String word : List.of("가람", "나래", "다솜")) {
            when(wordService.findNoun(word)).thenAnswer(call -> {
                asking.incrementAndGet();
                release.await();
                return Optional.empty();
            });
        }
        List<CompletableFuture<PlayVocabularyService.NounCheck>> checks = new ArrayList<>();
        for (String word : List.of("가람", "나래", "다솜")) {
            CompletableFuture<PlayVocabularyService.NounCheck> result = new CompletableFuture<>();
            service.checkNoun(1, word, result::complete);
            checks.add(result);
        }
        verify(wordService, timeout(1000).times(2)).findNoun(anyString());
        Thread.sleep(200); // 세 번째가 기다리지 않고 들어왔다면 이 사이에 불렸을 것이다
        assertThat(asking.get()).isEqualTo(2);

        release.countDown();
        for (var result : checks) assertThat(result.get(3, TimeUnit.SECONDS).noun()).isFalse();
        assertThat(asking.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("한 게임이 사전 자리를 다 잡고 있어도 다른 게임은 정해진 시간만 기다리고 이유를 받는다. 기다리다 실패하면 하루 한도를 쓰지 않는다")
    void dictionaryWait() throws Exception {
        service.dictionaryWaitMs = 200;
        for (String word : List.of("가람", "나래")) {
            when(wordService.findNoun(word)).thenAnswer(call -> {
                dictionary.await();
                return Optional.empty();
            });
        }
        List<CompletableFuture<PlayVocabularyService.NounCheck>> slow = new ArrayList<>();
        for (String word : List.of("가람", "나래")) {
            CompletableFuture<PlayVocabularyService.NounCheck> result = new CompletableFuture<>();
            service.checkNoun(1, word, result::complete);
            slow.add(result);
        }
        verify(wordService, timeout(1000).times(2)).findNoun(anyString());

        long start = System.nanoTime();
        assertThat(checkNoun(2, "다솜").error()).contains("밀려");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
        verify(wordService, never()).findNoun("다솜");

        dictionary.countDown();
        for (var result : slow) assertThat(result.get(3, TimeUnit.SECONDS).noun()).isFalse();
        // 하루 한도 3번 중 2번만 썼으므로, 기다리다 실패한 요청이 한도를 썼다면 이 확인은 "오늘은"으로 실패한다
        assertThat(checkNoun(3, "사과")).isEqualTo(new PlayVocabularyService.NounCheck(true, null));
    }

    @Test
    @DisplayName("단어 고르기: 사전 장애와 예상 밖 예외는 이유로 알리고, 고를 때마다 하루 한도를 쓴다")
    void randomNounFailures() throws Exception {
        when(wordService.findNounsStartingWith('가')).thenReturn(List.of(entry("가방"), entry("가방"), entry("가위")));
        when(wordService.findNounsStartingWith('장')).thenThrow(new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다"));
        when(wordService.findNounsStartingWith('오')).thenThrow(new IllegalStateException("비밀 정보"));

        assertThat(randomNoun(1, '가').word()).isIn("가방", "가위");
        assertThat(randomNoun(1, '장').error()).isEqualTo("사전 서비스에 연결할 수 없습니다");
        assertThat(randomNoun(1, '오').error()).isEqualTo("사전을 확인하지 못했습니다");
        // 하루 한도 3번을 다 썼다
        assertThat(randomNoun(1, '가').error()).contains("오늘은");
    }

    @Test
    @DisplayName("단어 고르기도 사전 자리를 함께 쓰고, 자리가 나지 않으면 정해진 시간 뒤 이유를 받는다")
    void randomNounWait() throws Exception {
        service.dictionaryWaitMs = 200;
        for (String word : List.of("가람", "나래")) {
            when(wordService.findNoun(word)).thenAnswer(call -> {
                dictionary.await();
                return Optional.empty();
            });
            service.checkNoun(1, word, result -> { });
        }
        verify(wordService, timeout(1000).times(2)).findNoun(anyString());

        assertThat(randomNoun(2, '가').error()).contains("밀려");
        verify(wordService, never()).findNounsStartingWith('가');
    }

    @Test
    @DisplayName("단어 고르기: DB에 고를 단어가 넉넉하면 사전과 하루 한도를 쓰지 않는다")
    void randomNounFromSaved() throws Exception {
        List<String> saved = List.of("가방", "가위", "가지", "가족", "가게", "가수", "가을", "가슴", "가치", "가로");
        when(wordService.findSavedNounNamesStartingWith('가')).thenReturn(saved);

        // 하루 한도(3)보다 많이 골라도 된다
        for (int i = 0; i < CALLS_PER_DAY + 2; i++) assertThat(randomNoun(1, '가').word()).isIn(saved);
        verify(wordService, never()).findNounsStartingWith('가');
    }

    @Test
    @DisplayName("단어 고르기: DB에 단어가 충분한지는 maxLength로 거르기 전 개수로 보고, 좁은 조건이어도 사전과 하루 한도를 쓰지 않는다")
    void randomNounMaxLengthUsesSaved() throws Exception {
        List<String> saved = List.of("가방", "가위", "가지", "가족", "가게", "가수", "가을", "가슴", "가치", "가나다라");
        when(wordService.findSavedNounNamesStartingWith('가')).thenReturn(saved);

        for (int i = 0; i < CALLS_PER_DAY + 2; i++) {
            CompletableFuture<PlayVocabularyService.RandomNoun> result = new CompletableFuture<>();
            service.randomNoun(1, '가', 2, result::complete);
            assertThat(result.get(3, TimeUnit.SECONDS).word()).hasSize(2).isIn(saved);
        }
        verify(wordService, never()).findNounsStartingWith('가');
    }

    @Test
    @DisplayName("단어 고르기: 사전 장애, 하루 한도, 사전 자리 때문에 사전에서 받지 못해도 DB에 고를 단어가 있으면 그 안에서 고른다")
    void randomNounFallsBackToSaved() throws Exception {
        List<String> saved = List.of("가방", "가위");
        when(wordService.findSavedNounNamesStartingWith('가')).thenReturn(saved);
        when(wordService.findNounsStartingWith('가')).thenThrow(new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다"));

        // 사전 자리를 얻지 못할 때: 다른 확인 두 개가 자리를 잡고 있다 (하루 한도 3번 중 2번을 쓴다)
        service.dictionaryWaitMs = 200;
        for (String word : List.of("가람", "나래")) {
            when(wordService.findNoun(word)).thenAnswer(call -> {
                dictionary.await();
                return Optional.empty();
            });
            service.checkNoun(2, word, result -> { });
        }
        verify(wordService, timeout(1000).times(2)).findNoun(anyString());
        assertThat(randomNoun(1, '가').word()).isIn(saved);
        dictionary.countDown();

        // 사전 장애 (남은 하루 한도 1번을 쓴다)
        assertThat(randomNoun(1, '가').word()).isIn(saved);
        // 하루 한도를 다 쓴 뒤
        assertThat(randomNoun(1, '가').word()).isIn(saved);
        verify(wordService, times(1)).findNounsStartingWith('가');
    }

    @Test
    @DisplayName("단어 고르기: DB에 단어가 넉넉해도 maxLength에 맞는 것이 없으면 사전을 본다")
    void randomNounAsksDictionaryWhenNoneFits() throws Exception {
        List<String> saved = List.of("가나다", "가나라", "가나마", "가나바", "가나사", "가나아", "가나자", "가나차", "가나카", "가나타");
        when(wordService.findSavedNounNamesStartingWith('가')).thenReturn(saved);
        when(wordService.findNounsStartingWith('가')).thenReturn(List.of(entry("가나다"), entry("가방")));

        CompletableFuture<PlayVocabularyService.RandomNoun> result = new CompletableFuture<>();
        service.randomNoun(1, '가', 2, result::complete);
        assertThat(result.get(3, TimeUnit.SECONDS).word()).isEqualTo("가방");
        verify(wordService, times(1)).findNounsStartingWith('가');
    }
}
