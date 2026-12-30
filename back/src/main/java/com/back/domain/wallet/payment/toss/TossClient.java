package com.back.domain.wallet.payment.toss;

import com.back.global.exception.ServiceException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

/**
 * 토스페이먼츠 승인 API를 부른다.
 * <p>
 * 실패를 "확실한 거절"(TossRejectedException)과 "결과를 모름"(TossUnknownResultException)으로 나눠 알린다.
 * 모르는 것을 거절로 다루면, 돈은 나갔는데 코인은 못 받는 주문이 생긴다.
 */
public class TossClient {
    // 돈이 나가지 않은 것이 확실한 에러 코드. 여기 없는 코드는 모두 "결과를 모름"으로 다룬다.
    // https://docs.tosspayments.com/reference/error-codes
    private static final Set<String> REJECTED_CODES = Set.of(
            "REJECT_CARD_COMPANY",
            "REJECT_CARD_PAYMENT",
            "REJECT_ACCOUNT_PAYMENT",
            "INVALID_REJECT_CARD",
            // 결제창 인증 뒤 10분이 지났다
            "NOT_FOUND_PAYMENT_SESSION",
            "NOT_FOUND_PAYMENT"
    );

    private final RestClient restClient;
    private final String secretKey;

    /**
     * @param restClient 토스 API 주소와 제한 시간이 정해진 클라이언트
     * @param secretKey  시크릿 키. 비어 있으면 충전 기능만 막힌다.
     */
    public TossClient(RestClient restClient, String secretKey) {
        this.restClient = restClient;
        this.secretKey = secretKey;
    }

    private record ConfirmReqBody(String paymentKey, String orderId, long amount) {
    }

    private record ConfirmResBody(String orderId, String status, long totalAmount) {
    }

    private record ErrorResBody(String code, String message) {
    }

    /**
     * 시크릿 키가 없으면 503-3으로 막는다.
     * 사전처럼 가짜 구현으로 대신하지 않는다. 운영에서 키를 빠뜨리면 결제 없이 코인이 지급되기 때문이다.
     */
    public void requireConfigured() {
        if (secretKey.isBlank()) throw new ServiceException("503-3", "지금은 코인을 충전할 수 없습니다.");
    }

    /**
     * 결제를 승인한다. 정상으로 끝나면 돈이 나간 것이다. 같은 값으로 다시 불러도 한 번만 승인된다.
     * 토스의 응답을 기다리는 동안 DB 연결을 붙잡지 않도록 트랜잭션 밖에서 부른다.
     *
     * @param amount 서버에 저장된 주문 금액
     * @throws TossRejectedException      토스가 확실히 거절했을 때
     * @throws TossUnknownResultException 승인됐는지 알 수 없을 때
     */
    public void confirm(String paymentKey, String orderId, long amount) {
        requireConfigured();

        ConfirmResBody res;
        try {
            res = restClient.post()
                    .uri("/v1/payments/confirm")
                    // 토스는 시크릿 키를 사용자 이름으로, 비밀번호는 빈 값으로 보내는 Basic 인증을 쓴다.
                    .headers(headers -> headers.setBasicAuth(secretKey, "", StandardCharsets.UTF_8))
                    .header("Idempotency-Key", idempotencyKey(paymentKey, orderId))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ConfirmReqBody(paymentKey, orderId, amount))
                    .retrieve()
                    .body(ConfirmResBody.class);
        } catch (RestClientResponseException e) {
            throw toException(e);
        } catch (RestClientException e) {
            // 시간 초과, 연결 끊김, 읽을 수 없는 응답. 요청은 토스에 도착했을 수 있다.
            throw new TossUnknownResultException("토스 승인 응답을 받지 못했습니다.", e);
        }

        // 200이어도 돈이 들어왔다는 뜻은 아니다. 가상계좌는 입금 전(WAITING_FOR_DEPOSIT)에도 200을 준다.
        if (res == null || !"DONE".equals(res.status())
                || !orderId.equals(res.orderId()) || res.totalAmount() != amount)
            throw new TossUnknownResultException("토스 승인 응답이 주문과 다릅니다: " + res, null);
    }

    /**
     * 같은 결제를 다시 요청하면 항상 같은 키가 나오게 한다. 토스는 같은 키의 요청에 처음 결과를 돌려준다.
     * paymentKey는 브라우저가 보낸 값이라 헤더에 그대로 넣지 않고 해시(UUID)로 바꾼다.
     */
    private static String idempotencyKey(String paymentKey, String orderId) {
        return UUID.nameUUIDFromBytes((orderId + ":" + paymentKey).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static RuntimeException toException(RestClientResponseException e) {
        ErrorResBody error = null;
        try {
            error = e.getResponseBodyAs(ErrorResBody.class);
        } catch (RuntimeException ignored) {
            // 본문이 토스 형식의 JSON이 아니다. 아래에서 "결과를 모름"으로 다룬다.
        }

        if (error != null && error.code() != null && REJECTED_CODES.contains(error.code()))
            return new TossRejectedException(error.message());

        return new TossUnknownResultException(
                "토스 승인 실패: HTTP " + e.getStatusCode().value() + " " + (error == null ? "" : error.code()), e);
    }
}
