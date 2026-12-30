package com.back.domain.wallet.payment.toss;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/** 토스페이먼츠를 부르는 클라이언트를 만든다. */
@Configuration
public class TossConfig {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    // 카드사 승인까지 기다리므로 사전 API보다 길게 둔다. 짧으면 승인된 결제를 "결과를 모름"으로 만들게 된다.
    // 트랜잭션 밖에서 부르므로 기다리는 동안 DB 연결은 붙잡지 않는다.
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    /** @param secretKey 토스 시크릿 키. 설정이 없으면 빈 문자열이 들어온다. */
    @Bean
    public TossClient tossClient(
            @Value("${custom.payment.toss.secretKey:}") String secretKey,
            @Value("${custom.payment.toss.baseUrl}") String baseUrl
    ) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        // 기본값은 "끝없이 기다림"이라 꼭 정해 둔다.
        requestFactory.setReadTimeout(READ_TIMEOUT);

        return new TossClient(RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build(), secretKey);
    }
}
