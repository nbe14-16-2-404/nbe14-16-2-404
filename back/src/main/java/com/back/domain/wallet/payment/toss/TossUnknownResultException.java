package com.back.domain.wallet.payment.toss;

/**
 * 승인 결과를 알 수 없다 (시간 초과, 토스 서버 오류 등). 돈이 나갔을 수도 있으므로 주문을 실패로 끝내면 안 된다.
 */
public class TossUnknownResultException extends RuntimeException {
    /** @param message 로그에 남길 원인. 사용자에게는 보여 주지 않는다. */
    public TossUnknownResultException(String message, Throwable cause) {
        super(message, cause);
    }
}
