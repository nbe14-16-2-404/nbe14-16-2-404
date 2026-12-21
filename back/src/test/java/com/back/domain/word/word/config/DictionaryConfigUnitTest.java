package com.back.domain.word.word.config;

import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.FakeDictionaryService;
import com.back.domain.word.word.service.StdictDictionaryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DictionaryConfig가 키 유무에 따라 어떤 사전을 고르는지 확인한다.
 * 스프링을 띄우지 않고 메서드를 직접 부른다. 고르는 조건만 보면 되므로 그쪽이 빠르고, 실패 원인도 바로 보인다.
 * (스프링이 실제로 이 빈을 주입하는지는 DictionaryConfigTest가 확인한다)
 */
public class DictionaryConfigUnitTest {
    private static final String SEARCH_URL = "https://dictionary.test/api/search.do";

    private final DictionaryConfig dictionaryConfig = new DictionaryConfig();

    /**
     * 사전을 고르는 메서드를 부른다.
     * 저장소와 ObjectMapper는 사전을 만들 때 보관만 하고 쓰지 않으므로 null을 넘긴다.
     */
    private DictionaryService choose(String apiKey) {
        return dictionaryConfig.dictionaryService(apiKey, SEARCH_URL, null, null);
    }

    @Test
    @DisplayName("키가 비어 있으면 가짜 사전을 고른다")
    void t1() {
        assertThat(choose("")).isInstanceOf(FakeDictionaryService.class);
    }

    @Test
    @DisplayName("키가 공백뿐이어도 가짜 사전을 고른다")
    void t2() {
        // .env에 "KEY= "처럼 공백만 들어간 경우를 키가 없는 것과 같게 본다.
        assertThat(choose("   ")).isInstanceOf(FakeDictionaryService.class);
    }

    @Test
    @DisplayName("키가 있으면 표준국어대사전 Open API를 부르는 실제 사전을 고른다")
    void t3() {
        // 사전을 만들기만 하고 조회하지는 않으므로, 실제 사전 서버로 요청이 나가지 않는다.
        assertThat(choose("0123456789ABCDEF0123456789ABCDEF")).isInstanceOf(StdictDictionaryService.class);
    }
}
