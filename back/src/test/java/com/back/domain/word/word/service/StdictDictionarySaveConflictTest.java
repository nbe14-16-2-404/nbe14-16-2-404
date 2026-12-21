package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 사전에서 받은 단어를 저장할 때, 다른 요청이 같은 단어를 먼저 저장한 경우를 확인한다. (WORD-59)
 * <p>
 * 사전 조회가 트랜잭션 밖으로 나오면서 같은 단어를 두 요청이 동시에 저장하려 할 수 있다.
 * 진짜 동시 요청은 순서를 맞추기 어려워서, 저장소를 가짜(mock)로 바꿔 "조회할 때는 없었는데 저장할 때는 있는" 순간을 만든다.
 * <p>
 * StdictDictionaryServiceTest와 나눈 이유: 그 클래스는 @Transactional이라 저장 충돌이 나면 테스트의 트랜잭션이 롤백 전용이 된다.
 * 여기서 확인하려는 재시도는 바깥 트랜잭션이 없을 때만 동작하므로, DB 없이 저장소만 가짜로 둔다.
 */
public class StdictDictionarySaveConflictTest {
    private static final String SEARCH_URL = "https://dictionary.test/api/search.do";

    private WordRepository wordRepository;
    private MockRestServiceServer server;
    private StdictDictionaryService dictionaryService;

    @BeforeEach
    void setUp() {
        wordRepository = mock(WordRepository.class);
        // DB에 캐시된 단어가 없어서 사전 API를 부르게 한다.
        when(wordRepository.findFirstByNameOrderByIdAsc(any())).thenReturn(Optional.empty());
        // 저장은 한 번 시도할 때 두 번 불린다: 이미 있는 단어의 범주 채우기(이 테스트에서는 늘 빈 목록) → 새 단어 저장.
        // 새 단어 저장(비어 있지 않은 목록)은 다른 요청이 먼저 넣은 탓에 늘 유니크 제약에 걸리게 한다.
        // 주의: when(saveAll(argThat(...)))를 조건별로 두 번 쓰면, 두 번째 when을 부를 때 첫 번째 조건이 null로 불려 깨진다.
        // 그래서 하나의 thenAnswer 안에서 목록을 보고 나눈다.
        when(wordRepository.saveAll(any())).thenAnswer(invocation -> {
            Iterable<?> words = invocation.getArgument(0);

            if (words.iterator().hasNext()) {
                throw new DataIntegrityViolationException("dictionary_code 유니크 제약 위반 (테스트)");
            }

            return List.of();
        });

        RestClient.Builder builder = RestClient.builder().baseUrl(SEARCH_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        dictionaryService = new StdictDictionaryService(builder.build(), "test-key", wordRepository, new ObjectMapper());

        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "channel": {
                            "total": 1,
                            "item": [{
                              "target_code": "404765",
                              "word": "나무",
                              "pos": "명사",
                              "sense": {"definition": "줄기나 가지가 목질로 된 여러해살이 식물.", "type": "일반어"}
                            }]
                          }
                        }
                        """, MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("저장하다 유니크 제약에 걸리면 다시 조회해서, 다른 요청이 저장한 단어를 돌려준다")
    void t1() {
        Word savedByOther = new Word("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "");
        // 첫 조회에서는 없고, 충돌 뒤 다시 조회하면 다른 요청이 저장한 단어가 보인다.
        when(wordRepository.findByDictionaryCodeIn(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(savedByOther));

        Optional<DictionaryEntry> found = dictionaryService.findNoun("나무");

        // 500이 아니라 정상 결과가 나온다.
        assertThat(found).map(DictionaryEntry::dictionaryCode).contains("404765");
        // 처음 조회 + 충돌 뒤 다시 조회. 사전 API는 다시 부르지 않는다. (server.verify)
        verify(wordRepository, times(2)).findByDictionaryCodeIn(any());
        server.verify();
    }

    @Test
    @DisplayName("다시 시도해도 저장에 실패하면 예외를 그대로 올린다")
    void t2() {
        // 다시 조회해도 계속 없다: 경쟁이 아니라 다른 문제(예: 다른 제약 위반)라는 뜻이다.
        when(wordRepository.findByDictionaryCodeIn(any())).thenReturn(List.of());

        // 한 번만 다시 시도하고 멈춘다. 무한히 다시 시도하지 않는다.
        assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                .isInstanceOf(DataIntegrityViolationException.class);
        verify(wordRepository, times(2)).findByDictionaryCodeIn(any());
    }

    @Test
    @DisplayName("바깥 트랜잭션 안에서 저장 충돌이 나면 다시 시도하지 않고 원래 예외를 올린다")
    void t3() {
        Word savedByOther = new Word("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "");
        // 다시 조회하면 찾을 수 있는 상황이어도, 트랜잭션 안이면 다시 시도하지 않아야 한다.
        when(wordRepository.findByDictionaryCodeIn(any()))
                .thenReturn(List.of())
                .thenReturn(List.of(savedByOther));

        // 진짜 트랜잭션을 열지 않고 "트랜잭션 중"이라는 표시만 켠다. 이 테스트는 DB 없이 돈다.
        TransactionSynchronizationManager.setActualTransactionActive(true);

        try {
            // 롤백 전용이 된 트랜잭션에서 예외를 삼키면 커밋할 때 원인 모를 예외로 바뀐다. 그래서 원래 예외가 그대로 나와야 한다.
            assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            verify(wordRepository, times(1)).findByDictionaryCodeIn(any());
        } finally {
            // 표시는 스레드에 남으므로 꼭 되돌린다. 남겨 두면 같은 스레드에서 도는 다른 테스트가 트랜잭션 중으로 착각한다.
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
