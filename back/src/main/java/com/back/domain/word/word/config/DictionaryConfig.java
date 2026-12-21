package com.back.domain.word.word.config;

import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.FakeDictionaryService;
import com.back.domain.word.word.service.StdictDictionaryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * 어떤 사전 구현을 쓸지 고른다.
 * 사전 API 키가 없는 환경(테스트, CI, 키를 아직 받지 않은 팀원의 로컬)에서도 서버가 뜨게 하려는 것이다.
 */
@Configuration
@Slf4j // log 필드를 만들어 준다
public class DictionaryConfig {
    // 사전 서버에 연결될 때까지 기다리는 시간
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    // 연결된 뒤 응답을 기다리는 시간. 실제 서버는 일치 검색에 약 0.5초, 봇 후보 10개를 받는 시작 검색에 약 1초가 걸린다.
    // 단어 제출은 대전 행을 잠근 채 사전을 부르므로, 사전이 느리면 그 대전의 다른 요청도 함께 기다린다. 그래서 오래 붙잡지 않는다.
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    /**
     * 사전 API 키가 비어 있으면 가짜 사전을, 있으면 표준국어대사전 Open API를 부르는 실제 사전을 쓴다.
     * 조건부 애너테이션(@ConditionalOnProperty) 대신 if로 고르는 이유:
     * 키가 "없을 때"와 "빈 문자열일 때"를 똑같이 다루기 쉽고, 읽는 사람이 바로 이해할 수 있다.
     *
     * @param apiKey         표준국어대사전 Open API 키. ":" 뒤가 비어 있어서, 설정이 없으면 빈 문자열이 들어온다.
     * @param searchUrl      사전 검색 API 주소
     * @param wordRepository 실제 사전이 찾은 단어를 저장하는 데 쓴다
     * @param objectMapper   실제 사전이 응답 JSON을 읽는 데 쓴다
     */
    @Bean
    public DictionaryService dictionaryService(
            @Value("${custom.dictionary.apiKey:}") String apiKey,
            @Value("${custom.dictionary.searchUrl:https://kdict.korean.go.kr/standard/api/search.do}") String searchUrl,
            WordRepository wordRepository,
            ObjectMapper objectMapper
    ) {
        if (apiKey.isBlank()) {
            // 운영에서 키 등록을 빠뜨려도 서버는 정상으로 뜨고, 사용자는 거의 모든 단어가 "사전에 없음"으로 거절된다.
            // 원인이 설정 누락임을 로그로 알 수 있게 경고를 남긴다.
            // TODO WORD-41: 운영(prod) 프로필에서는 키가 없으면 서버 시작을 실패시킨다. Render에 키를 등록한 뒤에 넣는다.
            //  (먼저 넣으면 키가 없는 운영 서버가 뜨지 못한다)
            log.warn("사전 API 키(custom.dictionary.apiKey)가 없어 가짜 사전(FakeDictionaryService)을 씁니다. 하드코딩한 단어만 조회됩니다.");
            return new FakeDictionaryService();
        }

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(READ_TIMEOUT);

        RestClient restClient = RestClient.builder()
                .baseUrl(searchUrl)
                .requestFactory(requestFactory)
                .build();

        // 키 자체는 로그에 남기지 않는다.
        log.info("사전 API 키가 있어 표준국어대사전 Open API(StdictDictionaryService)를 씁니다.");
        return new StdictDictionaryService(restClient, apiKey, wordRepository, objectMapper);
    }
}
