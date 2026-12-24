package com.back.domain.word.word.service;

import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 미리 받을 글자를 올바르게 고르는지 확인한다.
 */
class BotWordPrefetcherTest {
    // 진짜 DB 대신 정해 준 값을 돌려주는 가짜(mock). 스프링을 띄우지 않아 빠르다
    private final WordRepository wordRepository = mock(WordRepository.class);
    private final DictionaryService dictionaryService = mock(DictionaryService.class);
    private final BotWordPrefetcher prefetcher = new BotWordPrefetcher(wordRepository, dictionaryService);

    @Test
    @DisplayName("두음법칙 글자를 더하고, 중복과 이미 충분한 글자는 뺀다.")
    void t1() {
        when(wordRepository.findLastCharsOrderByFrequency()).thenReturn(List.of("력", "석", "역"));
        when(wordRepository.findFirstCharsWithEnoughWords(StdictDictionaryService.ENOUGH_CANDIDATES))
                .thenReturn(List.of("석"));

        assertThat(prefetcher.findCharsToPrefetch()).containsExactly('력', '역');
    }

    @Test
    @DisplayName("한 글자를 받지 못해도 다음 실행에서 다음 글자를 받는다.")
    void t2() {
        when(wordRepository.findLastCharsOrderByFrequency()).thenReturn(List.of("석", "과"));
        // 석을 받을 때는 사전이 고장 난 것처럼 예외를 던진다
        when(dictionaryService.findNounsStartingWith('석')).thenThrow(new ServiceException("503-1", "사전 장애"));

        // 10초를 기다리지 않고 직접 두 번 부른다
        prefetcher.prefetchNext(); // 석: 실패
        prefetcher.prefetchNext(); // 과: 성공

        // verify: 이 메서드가 정말 불렸는지 확인한다
        verify(dictionaryService).findNounsStartingWith('석');
        verify(dictionaryService).findNounsStartingWith('과');
    }

    @Test
    @DisplayName("받을 글자가 많아도 최대 글자 수까지만 고른다.")
    void t3() {
        // '가'부터 이어지는 글자를 최대보다 하나 많게 만든다. 모두 ㄱ으로 시작해 두음법칙으로 늘어나지 않는다
        List<String> lastChars = IntStream.rangeClosed(0, BotWordPrefetcher.MAX_CHARS)
                .mapToObj(i -> String.valueOf((char) ('가' + i)))
                .toList();
        when(wordRepository.findLastCharsOrderByFrequency()).thenReturn(lastChars);

        assertThat(prefetcher.findCharsToPrefetch()).hasSize(BotWordPrefetcher.MAX_CHARS);
    }
}
