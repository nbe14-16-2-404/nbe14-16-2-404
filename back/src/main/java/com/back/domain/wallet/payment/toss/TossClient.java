package com.back.domain.wallet.payment.toss;

import com.back.global.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;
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
 * 실패를 "확실한 거절"(TossRejectedException), "그런 결제가 없음"(TossPaymentNotFoundException),
 * "결과를 모름"(TossUnknownResultException)으로 나눠 알린다.
 * 모르는 것을 거절로 다루면, 돈은 나갔는데 코인은 못 받는 주문이 생긴다.
 * 승인 요청에 모르는 에러가 오면 결제를 조회해 실제 상태로 정한다.
 */
@Slf4j
public class TossClient {
    private static final String TEST_KEY_PREFIX = "test_";

    // 카드사·은행이 거절해 돈이 나가지 않은 것이 확실한 에러 코드.
    // 이 목록과 NOT_FOUND_CODES에 없는 코드는 모두 "결과를 모름"으로 다룬다.
    // https://docs.tosspayments.com/reference/error-codes
    private static final Set<String> REJECTED_CODES = Set.of(
            "REJECT_CARD_COMPANY",
            "REJECT_CARD_PAYMENT",
            "REJECT_ACCOUNT_PAYMENT",
            "INVALID_REJECT_CARD",
            // 쓸 수 없는 카드
            "INVALID_STOPPED_CARD",
            "INVALID_CARD_LOST_OR_STOLEN",
            "INVALID_CARD_EXPIRATION",
            "INVALID_CARD_NUMBER",
            // 쓸 수 없는 계좌
            "RESTRICTED_TRANSFER_ACCOUNT",
            "INVALID_ACCOUNT_INFO_RE_REGISTER",
            "REJECT_TOSSPAY_INVALID_ACCOUNT",
            // 한도 초과
            "EXCEED_MAX_AMOUNT",
            "EXCEED_MAX_PAYMENT_AMOUNT",
            "EXCEED_MAX_DAILY_PAYMENT_COUNT",
            "EXCEED_MAX_MONTHLY_PAYMENT_AMOUNT",
            "EXCEED_MAX_ONE_DAY_AMOUNT",
            "EXCEED_MAX_ONE_DAY_WITHDRAW_AMOUNT",
            "EXCEED_MAX_ONE_TIME_WITHDRAW_AMOUNT"
    );
    // 보낸 paymentKey의 결제가 없다. 뒤의 것은 결제창 인증 뒤 승인할 수 있는 시간이 지난 경우다.
    private static final Set<String> NOT_FOUND_CODES = Set.of("NOT_FOUND_PAYMENT", "NOT_FOUND_PAYMENT_SESSION");

    // 결제를 조회했을 때 승인되지 않고 끝난 상태. ABORTED는 승인 실패, EXPIRED는 승인 없이 유효 시간이 지난 것이다.
    private static final Set<String> NOT_PAID_STATUSES = Set.of("ABORTED", "EXPIRED");

    private final RestClient restClient;
    private final String secretKey;

    /**
     * @param restClient 토스 API 주소와 제한 시간이 정해진 클라이언트
     * @param secretKey  테스트 시크릿 키. 비어 있거나 테스트 키가 아니면 충전 기능만 막힌다.
     */
    public TossClient(RestClient restClient, String secretKey) {
        this.restClient = restClient;

        // 라이브 키를 잘못 넣으면 실제 돈이 나가므로 키가 없는 것처럼 다룬다. 키 값은 로그에 남기지 않는다.
        boolean usable = secretKey.isBlank() || secretKey.startsWith(TEST_KEY_PREFIX);
        if (!usable) log.error("토스 시크릿 키가 테스트 키(test_)가 아니어서 코인 충전을 막습니다.");
        this.secretKey = usable ? secretKey : "";
    }

    private record ConfirmReqBody(String paymentKey, String orderId, long amount) {
    }

    /** 토스의 결제 정보. 승인과 조회가 같은 모양으로 응답한다. */
    private record PaymentResBody(String orderId, String status, long totalAmount) {
        /** 이 주문의 금액이 실제로 결제됐는지 확인한다. */
        boolean isPaid(String expectedOrderId, long expectedAmount) {
            return "DONE".equals(status) && expectedOrderId.equals(orderId) && totalAmount == expectedAmount;
        }
    }

    private record ErrorResBody(String code, String message) {
    }

    /**
     * 쓸 수 있는 시크릿 키가 없으면 503-3으로 막는다.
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
     * @throws TossRejectedException        토스가 확실히 거절했을 때
     * @throws TossPaymentNotFoundException paymentKey의 결제가 토스에 없을 때
     * @throws TossUnknownResultException   승인됐는지 알 수 없을 때
     */
    public void confirm(String paymentKey, String orderId, long amount) {
        requireConfigured();

        PaymentResBody res;
        try {
            res = restClient.post()
                    .uri("/v1/payments/confirm")
                    // 토스는 시크릿 키를 사용자 이름으로, 비밀번호는 빈 값으로 보내는 Basic 인증을 쓴다.
                    .headers(headers -> headers.setBasicAuth(secretKey, "", StandardCharsets.UTF_8))
                    .header("Idempotency-Key", idempotencyKey(paymentKey, orderId))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ConfirmReqBody(paymentKey, orderId, amount))
                    .retrieve()
                    .body(PaymentResBody.class);
        } catch (RestClientResponseException e) {
            RuntimeException failure = toException(e);
            if (!(failure instanceof TossUnknownResultException unknown)) throw failure;

            // 같은 멱등성 키로 다시 요청해도 토스는 처음의 에러를 그대로 돌려준다. 재시도로는 풀리지 않으므로 조회한다.
            checkPaidByLookup(paymentKey, orderId, amount, unknown);
            return;
        } catch (RestClientException e) {
            // 시간 초과, 연결 끊김, 읽을 수 없는 응답. 요청은 토스에 도착했을 수 있다.
            // 바로 조회하면 사용자가 두 배로 기다릴 수 있어 여기서 끝낸다. 다시 요청하면 처음 결과를 받는다.
            throw new TossUnknownResultException("토스 승인 응답을 받지 못했습니다.", e);
        }

        // 200이어도 돈이 들어왔다는 뜻은 아니다. 가상계좌는 입금 전(WAITING_FOR_DEPOSIT)에도 200을 준다.
        if (res == null || !res.isPaid(orderId, amount))
            throw new TossUnknownResultException("토스 승인 응답이 주문과 다릅니다: " + res, null);
    }

    /**
     * 결제를 조회해 승인됐는지 확인한다. 정상으로 끝나면 돈이 나간 것이다.
     *
     * @param unknown 승인 요청이 실패한 원인. 조회로도 알 수 없으면 그대로 던진다.
     * @throws TossRejectedException 승인되지 않고 끝난 결제일 때
     */
    private void checkPaidByLookup(String paymentKey, String orderId, long amount, TossUnknownResultException unknown) {
        PaymentResBody payment;
        try {
            payment = restClient.get()
                    // paymentKey는 브라우저가 보낸 값이라 이어 붙이지 않고 변수로 넣어 인코딩되게 한다.
                    .uri("/v1/payments/{paymentKey}", paymentKey)
                    .headers(headers -> headers.setBasicAuth(secretKey, "", StandardCharsets.UTF_8))
                    .retrieve()
                    .body(PaymentResBody.class);
        } catch (RestClientException e) {
            unknown.addSuppressed(e);
            throw unknown;
        }

        // 다른 주문의 paymentKey를 보냈을 수 있으므로 주문 번호가 같을 때만 믿는다.
        // status가 없는 응답도 여기서 거른다 (Set.of의 contains는 null을 받으면 예외를 던진다).
        if (payment == null || payment.status() == null || !orderId.equals(payment.orderId())) throw unknown;
        if (payment.isPaid(orderId, amount)) return;
        if (NOT_PAID_STATUSES.contains(payment.status())) throw new TossRejectedException("승인되지 않은 결제입니다.");

        throw unknown;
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

        if (error != null && error.code() != null) {
            if (REJECTED_CODES.contains(error.code())) return new TossRejectedException(error.message());
            if (NOT_FOUND_CODES.contains(error.code())) return new TossPaymentNotFoundException(error.message());
        }

        return new TossUnknownResultException(
                "토스 승인 실패: HTTP " + e.getStatusCode().value() + " " + (error == null ? "" : error.code()), e);
    }
}
