package com.back.domain.word.word.config;

import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.FakeDictionaryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 어떤 사전 구현을 쓸지 고른다.
 * 사전 API 키가 없는 환경(테스트, CI, 키를 아직 받지 않은 팀원의 로컬)에서도 서버가 뜨게 하려는 것이다.
 */
@Configuration
@Slf4j // log 필드를 만들어 준다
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
            // 운영에서 키 등록을 빠뜨려도 서버는 정상으로 뜨고, 사용자는 거의 모든 단어가 "사전에 없음"으로 거절된다.
            // 원인이 설정 누락임을 로그로 알 수 있게 경고를 남긴다.
            // TODO WORD-41: 운영(prod) 프로필에서는 키가 없으면 서버 시작을 실패시킨다.
            log.warn("사전 API 키(custom.dictionary.apiKey)가 없어 가짜 사전(FakeDictionaryService)을 씁니다. 하드코딩한 단어만 조회됩니다.");
            return new FakeDictionaryService();
        }

        // 키를 넣은 사람이 실제 사전이 붙었다고 오해하지 않게 경고를 남긴다.
        // TODO WORD-41: 표준국어대사전 API를 부르는 실제 구현으로 교체하고, 이 경고도 지운다.
        log.warn("사전 API 키가 있지만 실제 구현이 아직 없어(WORD-41) 가짜 사전(FakeDictionaryService)을 씁니다.");
        return new FakeDictionaryService();
    }
}
