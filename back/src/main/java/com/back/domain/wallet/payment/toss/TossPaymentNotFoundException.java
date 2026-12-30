package com.back.domain.wallet.payment.toss;

/**
 * 보낸 paymentKey의 결제가 토스에 없다 (잘못된 키이거나 결제 시간이 지남).
 * 이 주문이 결제되지 않았다는 뜻은 아니다. 다른 키로 이미 승인됐을 수 있으므로 주문을 실패로 끝내면 안 된다.
 */
public class TossPaymentNotFoundException extends RuntimeException {
    /** @param message 토스가 준 사유. 사용자에게 그대로 보여 준다. */
    public TossPaymentNotFoundException(String message) {
        super(message);
    }
}
