package com.back.domain.wallet.payment.toss;

import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 토스 승인 요청의 모양과, 응답을 거절·모름으로 나누는 규칙 테스트. 가짜 서버를 쓴다. */
class TossClientTest {
    static final String URL = "https://toss.test/v1/payments/confirm";

    MockRestServiceServer server;
    TossClient tossClient;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://toss.test");
        server = MockRestServiceServer.bindTo(builder).build();
        tossClient = new TossClient(builder.build(), "test_secret");
    }

    @Test
    @DisplayName("시크릿 키로 인증하고, 같은 결제를 다시 요청하면 같은 멱등성 키를 보낸다")
    void request() {
        List<String> keys = new ArrayList<>();
        // 토스 문서의 방식: base64("시크릿키:")
        String auth = "Basic " + Base64.getEncoder().encodeToString("test_secret:".getBytes(StandardCharsets.UTF_8));
        server.expect(ExpectedCount.times(3), requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", auth))
                .andExpect(content().json("{\"orderId\": \"order\", \"amount\": 1000}"))
                .andExpect(request -> keys.add(request.getHeaders().getFirst("Idempotency-Key")))
                .andRespond(withSuccess(body("DONE", 1000), MediaType.APPLICATION_JSON));

        tossClient.confirm("payKey", "order", 1000);
        tossClient.confirm("payKey", "order", 1000);
        tossClient.confirm("otherPayKey", "order", 1000);

        assertThat(keys.get(0)).isNotBlank().isEqualTo(keys.get(1)).isNotEqualTo(keys.get(2));
        server.verify();
    }

    @Test
    @DisplayName("카드사 거절은 거절로 알리고, 토스가 준 사유를 전한다")
    void rejected() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\": \"REJECT_CARD_COMPANY\", \"message\": \"결제 승인이 거절되었습니다.\"}"));

        assertThatThrownBy(() -> tossClient.confirm("payKey", "order", 1000))
                .isInstanceOf(TossRejectedException.class).hasMessage("결제 승인이 거절되었습니다.");
    }

    @Test
    @DisplayName("시간 초과, 서버 오류, 모르는 에러 코드는 결과를 모르는 것으로 알린다")
    void unknown() {
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException()));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                .contentType(MediaType.TEXT_HTML).body("<html></html>"));
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\": \"ALREADY_PROCESSED_PAYMENT\", \"message\": \"이미 처리된 결제 입니다.\"}"));

        for (int i = 0; i < 3; i++) assertUnknown();
        server.verify();
    }

    @Test
    @DisplayName("200이어도 입금 전이거나 금액이 다르면 승인으로 보지 않는다")
    void successButNotPaid() {
        server.expect(requestTo(URL)).andRespond(withSuccess(body("WAITING_FOR_DEPOSIT", 1000), MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess(body("DONE", 10), MediaType.APPLICATION_JSON));

        assertUnknown();
        assertUnknown();
    }

    @Test
    @DisplayName("시크릿 키가 없으면 토스를 부르지 않고 503-3으로 막는다")
    void noKey() {
        TossClient noKeyClient = new TossClient(RestClient.create(), "");

        assertThatThrownBy(() -> noKeyClient.confirm("payKey", "order", 1000))
                .isInstanceOfSatisfying(ServiceException.class,
                        e -> assertThat(e.getRsData().resultCode()).isEqualTo("503-3"));
        assertThatCode(tossClient::requireConfigured).doesNotThrowAnyException();
    }

    private void assertUnknown() {
        assertThatThrownBy(() -> tossClient.confirm("payKey", "order", 1000))
                .isInstanceOf(TossUnknownResultException.class);
    }

    /** 토스의 승인 응답. 우리가 쓰지 않는 필드(method)가 있어도 읽을 수 있어야 한다. */
    private static String body(String status, long totalAmount) {
        return "{\"orderId\": \"order\", \"status\": \"%s\", \"totalAmount\": %d, \"method\": \"카드\"}"
                .formatted(status, totalAmount);
    }
}
