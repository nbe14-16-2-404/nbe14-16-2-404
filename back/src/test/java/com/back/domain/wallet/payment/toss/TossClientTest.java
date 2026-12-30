package com.back.domain.wallet.payment.toss;

import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
    static final String LOOKUP_URL = "https://toss.test/v1/payments/payKey";

    // 토스 문서의 방식: base64("시크릿키:")
    static final String AUTH =
            "Basic " + Base64.getEncoder().encodeToString("test_secret:".getBytes(StandardCharsets.UTF_8));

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
        server.expect(ExpectedCount.times(3), requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", AUTH))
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

    @ParameterizedTest
    @ValueSource(strings = {"INVALID_STOPPED_CARD", "INVALID_CARD_EXPIRATION", "RESTRICTED_TRANSFER_ACCOUNT", "EXCEED_MAX_AMOUNT"})
    @DisplayName("쓸 수 없는 카드·계좌와 한도 초과도 조회 없이 거절로 알린다")
    void rejectedByCardOrLimit(String code) {
        expectError(code);

        assertThatThrownBy(() -> tossClient.confirm("payKey", "order", 1000))
                .isInstanceOf(TossRejectedException.class);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"NOT_FOUND_PAYMENT", "NOT_FOUND_PAYMENT_SESSION"})
    @DisplayName("보낸 paymentKey의 결제가 없으면 거절과 구분해 알린다")
    void paymentNotFound(String code) {
        expectError(code);

        assertThatThrownBy(() -> tossClient.confirm("payKey", "order", 1000))
                .isInstanceOf(TossPaymentNotFoundException.class);
        server.verify();
    }

    @Test
    @DisplayName("시간 초과는 조회하지 않고, 결과를 모르는 것으로 알린다")
    void timeout() {
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException()));

        assertUnknown();
        server.verify();
    }

    @Test
    @DisplayName("모르는 에러가 와도 조회해 보니 승인된 결제면 정상으로 끝난다")
    void errorButPaid() {
        expectServerError();
        server.expect(requestTo(LOOKUP_URL)).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", AUTH))
                .andRespond(withSuccess(body("DONE", 1000), MediaType.APPLICATION_JSON));
        expectError("ALREADY_PROCESSED_PAYMENT");
        expectLookup(body("DONE", 1000));

        for (int i = 0; i < 2; i++)
            assertThatCode(() -> tossClient.confirm("payKey", "order", 1000)).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    @DisplayName("모르는 에러 뒤에 조회해 보니 승인되지 않고 끝난 결제면 거절로 알린다")
    void errorAndNotPaid() {
        for (String status : List.of("ABORTED", "EXPIRED")) {
            expectServerError();
            expectLookup(body(status, 1000));
        }

        for (int i = 0; i < 2; i++)
            assertThatThrownBy(() -> tossClient.confirm("payKey", "order", 1000))
                    .isInstanceOf(TossRejectedException.class);
        server.verify();
    }

    @Test
    @DisplayName("조회로도 승인 여부를 알 수 없거나 주문과 다른 결제면 결과를 모르는 것으로 알린다")
    void errorAndStillUnknown() {
        List<String> payments = List.of(
                body("IN_PROGRESS", 1000),
                body("DONE", 10),
                // 상태가 빠진 응답
                "{\"orderId\": \"order\", \"totalAmount\": 1000}",
                // 다른 주문의 paymentKey를 보낸 경우. 승인으로도 거절로도 다루지 않는다.
                body("DONE", 1000).replace("\"order\"", "\"otherOrder\""),
                body("ABORTED", 1000).replace("\"order\"", "\"otherOrder\"")
        );
        for (String payment : payments) {
            expectServerError();
            expectLookup(payment);
        }
        // 조회까지 실패한 경우
        expectServerError();
        server.expect(requestTo(LOOKUP_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        for (int i = 0; i < payments.size() + 1; i++) assertUnknown();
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

    @Test
    @DisplayName("테스트 키가 아니면 실제 돈이 나가지 않게 키가 없는 것처럼 503-3으로 막는다")
    void liveKey() {
        TossClient liveKeyClient = new TossClient(RestClient.create(), "live_secret");

        assertThatThrownBy(liveKeyClient::requireConfigured)
                .isInstanceOfSatisfying(ServiceException.class,
                        e -> assertThat(e.getRsData().resultCode()).isEqualTo("503-3"));
    }

    /** 승인 요청에 토스 형식의 에러를 돌려준다. */
    private void expectError(String code) {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"code\": \"%s\", \"message\": \"사유\"}".formatted(code)));
    }

    /** 승인 요청에 거절인지 알 수 없는 에러를 돌려준다. */
    private void expectServerError() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY)
                .contentType(MediaType.TEXT_HTML).body("<html></html>"));
    }

    /** 이어지는 결제 조회에 이 응답을 돌려준다. */
    private void expectLookup(String payment) {
        server.expect(requestTo(LOOKUP_URL)).andRespond(withSuccess(payment, MediaType.APPLICATION_JSON));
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
