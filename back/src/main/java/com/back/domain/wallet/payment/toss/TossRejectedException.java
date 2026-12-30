package com.back.domain.wallet.payment.toss;

/** 토스가 승인을 확실히 거절했다. 돈이 나가지 않았으므로 주문을 실패로 끝내도 된다. */
public class TossRejectedException extends RuntimeException {
    /** @param message 토스가 준 거절 사유. 사용자에게 그대로 보여 준다. */
    public TossRejectedException(String message) {
        super(message);
    }
}
