package com.back.domain.wallet.payment.entity;

/**
 * 결제 상태. READY에서 시작해 DONE이나 FAILED가 된다. DONE은 다시 바뀌지 않는다.
 * <p>
 * 값을 추가하면 이미 있는 DB의 CHECK 제약도 함께 고쳐야 한다. ddl-auto: update는 제약을 바꾸지 않는다.
 */
public enum PaymentStatus {
    // 주문만 만든 상태. 토스의 응답을 못 받았을 때도 결과를 모르므로 READY로 둔다
    READY,
    // 승인되고 코인까지 지급한 상태
    DONE,
    // 토스가 승인을 확실히 거절한 상태
    FAILED
}
