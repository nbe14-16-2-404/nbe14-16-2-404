package com.back.domain.word.word.config;

import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.FakeDictionaryService;
import com.back.domain.word.word.service.StdictDictionaryService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 어떤 사전 구현을 쓸지 고른다.
 * 사전 API 키가 없는 환경(테스트, CI, 키를 아직 받지 않은 팀원의 로컬)에서도 서버가 뜨게 하려는 것이다.
 */
@Configuration
@Slf4j // log 필드를 만들어 준다
public class DictionaryConfig {
    // 사전 서버에 연결될 때까지 기다리는 시간
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    // 연결된 뒤 응답을 기다리는 시간. 실제 서버는 일치 검색에 약 0.5초, 봇 후보 10개를 받는 시작 검색에 약 1초가 걸린다.
    //
    // 짧게 두는 이유: 단어 제출은 트랜잭션 안에서 사전을 부른다. 사전 응답을 기다리는 동안 대전 행 잠금과 DB 연결을 계속 붙잡는데,
    // 운영 DB 연결은 5개뿐이라 느린 요청이 몇 개만 겹쳐도 로그인·조회 같은 다른 API까지 연결을 못 얻고 기다리게 된다.
    // 한 번의 단어 제출이 응답 전에 사전을 최대 3번 부르므로(단어 확인 1번 + 봇 후보 2글자 × 첫 쪽), 이 값이 곧 요청 하나가 연결을 잡는 시간을 정한다.
    // (무작위 쪽은 응답을 기다리지 않고 뒤에서 받는다. WORD-72)
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

    // 봇 후보의 무작위 쪽을 응답과 상관없이 받는 실행기. 사전 응답을 기다리는 동안 스레드가 노는 작업이라 가상 스레드를 쓴다.
    // 가상 스레드는 기다리는 동안 OS 스레드를 붙잡지 않아서, 공용 풀(ForkJoinPool.commonPool)처럼 다른 작업을 막지 않는다.
    // 빈으로 등록하지 않고 여기서만 쓴다. 다른 곳에서 주입받아 섞어 쓰지 않게 하려는 것이다. (DataStoreService와 같은 방식)
    private final ExecutorService randomPageExecutor = Executors.newVirtualThreadPerTaskExecutor();

    /**
     * 서버가 내려갈 때 실행기를 닫는다. close는 이미 시작한 무작위 쪽 받기가 끝날 때까지(최대 사전 타임아웃만큼) 기다린다.
     */
    @PreDestroy
    void closeRandomPageExecutor() {
        randomPageExecutor.close();
    }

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

        RestClient restClient = createRestClient(searchUrl, CONNECT_TIMEOUT, READ_TIMEOUT);

        // 키 자체는 로그에 남기지 않는다.
        log.info("사전 API 키가 있어 표준국어대사전 Open API(StdictDictionaryService)를 씁니다.");
        return new StdictDictionaryService(restClient, apiKey, wordRepository, objectMapper, randomPageExecutor);
    }

    /**
     * 사전 서버를 부를 HTTP 클라이언트를 만든다. 제한 시간을 넘기면 요청이 예외로 끝난다.
     * 제한 시간을 인자로 받는 이유: 테스트에서 짧은 값을 넣어, 시간 초과가 실제로 걸리는지 빠르게 확인하려는 것이다.
     *
     * @param searchUrl      사전 검색 API 주소
     * @param connectTimeout 서버에 연결될 때까지 기다리는 시간
     * @param readTimeout    연결된 뒤 응답을 기다리는 시간
     */
    static RestClient createRestClient(String searchUrl, Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        // 기본값은 "끝없이 기다림"이다. 이 줄이 빠지면 사전 서버가 응답을 멈췄을 때 요청이 영영 끝나지 않는다.
        requestFactory.setReadTimeout(readTimeout);

        return RestClient.builder()
                .baseUrl(searchUrl)
                .requestFactory(requestFactory)
                .build();
    }
}
