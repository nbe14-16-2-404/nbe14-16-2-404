package com.back.domain.wallet.ledger.entity;

/**
 * 원장 한 줄이 왜 생겼는지. 금액의 부호(+/-)와 함께 보면 돈의 흐름을 알 수 있다. (기획서 v2 6장 ERD)
 * <p>
 * 지금은 지급(GRANT), 충전(CHARGE), 구매(PURCHASE·SALE·FEE)를 쓴다. PAYOUT은 정산 기능이 들어올 때 쓴다.
 */
public enum LedgerEntryType {
    // 운영자 지급 (+). refId는 지급한 운영자의 회원 id
    GRANT,
    // 충전 (+). refId는 결제(payment) id
    CHARGE,
    // 구매 (-). refId는 구매(purchase) id
    PURCHASE,
    // 판매 수익 (+, 제작자의 수익 지갑). refId는 구매(purchase) id
    SALE,
    // 플랫폼 몫 (+, 플랫폼 지갑). 게임 상품은 수수료, 플랫폼 상품은 가격 전체다. refId는 구매(purchase) id
    FEE,
    // 정산 지급 (-). refId는 정산 요청(payout_request) id
    PAYOUT
}
