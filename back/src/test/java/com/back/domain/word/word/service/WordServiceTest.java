package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * WordService.search를 스프링 없이 확인한다.
 * <p>
 * 사전과 저장소를 Mockito 가짜로 바꿔 끼워 "사전이 실패하면 어떻게 되는가"를 만든다.
 * 스프링 테스트에서 사전을 바꿔 끼우면 테스트 컨텍스트가 하나 더 생겨 전체 테스트가 느려지므로, 이 경우는 단위 테스트로 본다.
 * 검색 쿼리와 정렬은 실제 DB가 필요해서 ApiV1WordControllerTest에서 확인한다.
 */
public class WordServiceTest {
    // 검색 결과로 쓸, DB에 이미 있는 단어
    private static final Word GRAPE_TREE = new Word("TEST-1", "포도나무", "포도의 나무.", "명사");

    private WordRepository wordRepository;
    private DictionaryService dictionaryService;
    private WordService wordService;

    @BeforeEach
    void setUp() {
        wordRepository = mock(WordRepository.class);
        dictionaryService = mock(DictionaryService.class);
        wordService = new WordService(wordRepository, dictionaryService);

        // DB 검색은 언제나 "포도나무" 한 건을 돌려준다고 정해 둔다.
        when(wordRepository.search(anyString(), any(Pageable.class)))
                .thenAnswer(invocation -> new PageImpl<>(List.of(GRAPE_TREE), invocation.getArgument(1), 1));
    }

    @Test
    @DisplayName("사전 서버에 문제가 있어도(503-1) 실패하지 않고 DB에 있는 단어를 돌려준다")
    void t1() {
        when(dictionaryService.findNoun("포도나"))
                .thenThrow(new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다."));

        Page<Word> result = wordService.search("포도나", 1, 20);

        assertThat(result.getContent()).containsExactly(GRAPE_TREE);
        // 사전에서 아무것도 받지 못했으므로 저장하지 않는다.
        verify(wordRepository, never()).save(any());
    }

    @Test
    @DisplayName("사전이 503-1이 아닌 오류를 내면 숨기지 않고 그대로 올린다")
    void t2() {
        when(dictionaryService.findNoun("포도"))
                .thenThrow(new ServiceException("400-5", "예상 밖의 오류"));

        assertThatThrownBy(() -> wordService.search("포도", 1, 20))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("400-5 : ");
    }

    @Test
    @DisplayName("사전에서 찾은 새 단어는 먼저 저장하고, 그다음 DB에서 검색한다")
    void t3() {
        when(dictionaryService.findNoun("포도"))
                .thenReturn(Optional.of(new DictionaryEntry("100", "포도", "포도나무의 열매.", "명사")));
        when(wordRepository.findByDictionaryCode("100")).thenReturn(Optional.empty());

        wordService.search("포도", 2, 10);

        // 저장이 검색보다 먼저여야 방금 저장한 단어가 결과에 들어간다.
        InOrder inOrder = inOrder(wordRepository);
        inOrder.verify(wordRepository).save(any(Word.class));
        // page는 1부터 받지만 PageRequest는 0부터 센다.
        inOrder.verify(wordRepository).search("포도", PageRequest.of(1, 10));
    }

    @Test
    @DisplayName("한글이 아닌 검색어는 사전도 DB도 보지 않는다")
    void t4() {
        Page<Word> result = wordService.search("%", 1, 20);

        assertThat(result.getContent()).isEmpty();
        verifyNoInteractions(dictionaryService);
        verify(wordRepository, never()).search(anyString(), any());
    }

    @Test
    @DisplayName("한 글자 검색어는 사전을 부르지 않고 DB에서만 찾는다")
    void t5() {
        Page<Word> result = wordService.search("포", 1, 20);

        assertThat(result.getContent()).containsExactly(GRAPE_TREE);
        verifyNoInteractions(dictionaryService);
    }
}
