package com.back.domain.wallet.payment.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 충전 상품. 회원은 이 중 하나만 고를 수 있고, 금액과 코인은 서버가 정한다.
 * <p>
 * DB에는 저장하지 않는다. 저장하면 상품을 추가할 때마다 이미 있는 테이블의 CHECK 제약도 고쳐야 한다.
 */
@Getter
@RequiredArgsConstructor
public enum ChargePackage {
    KRW_1000(1_000, 100),
    KRW_5000(5_000, 500),
    KRW_10000(10_000, 1_000);

    // 결제할 금액 (원)
    private final long amountKrw;
    // 받을 코인
    private final long coins;
}
