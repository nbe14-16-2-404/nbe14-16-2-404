package com.back.domain.word.word.config;

import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.FakeDictionaryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 어떤 사전 구현을 쓸지 고른다.
 * 사전 API 키가 없는 환경(테스트, CI, 키를 아직 받지 않은 팀원의 로컬)에서도 서버가 뜨게 하려는 것이다.
 */
@Configuration
public class DictionaryConfig {
    /**
     * 사전 API 키가 비어 있으면 가짜 사전을 쓴다.
     * 조건부 애너테이션(@ConditionalOnProperty) 대신 if로 고르는 이유:
     * 키가 "없을 때"와 "빈 문자열일 때"를 똑같이 다루기 쉽고, 읽는 사람이 바로 이해할 수 있다.
     *
     * @param apiKey 표준국어대사전 Open API 키. ":" 뒤가 비어 있어서, 설정이 없으면 빈 문자열이 들어온다.
     */
    @Bean
    public DictionaryService dictionaryService(@Value("${custom.dictionary.apiKey:}") String apiKey) {
        if (apiKey.isBlank()) {
            return new FakeDictionaryService();
        }

        // TODO WORD-41: 표준국어대사전 API를 부르는 실제 구현으로 교체한다.
        return new FakeDictionaryService();
    }
}
