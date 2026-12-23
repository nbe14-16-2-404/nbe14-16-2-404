package com.back.domain.shop.purchase.entity;

/**
 * 상품 가격을 제작자 몫과 플랫폼 몫으로 나눈 결과.
 * 두 값의 합은 항상 가격과 같다. 그래야 구매 한 건의 원장 합이 0이 된다.
 *
 * @param sellerAmount 제작자 몫
 * @param fee          플랫폼 몫
 */
public record PriceSplit(long sellerAmount, long fee) {
    // 플랫폼 수수료 30% (기획서 v2 4-5)
    private static final long FEE_PERCENT = 30;

    /** 게임 상품의 가격을 나눈다. 1코인보다 작은 수수료는 버린다. */
    public static PriceSplit ofGameProduct(long price) {
        // 돈 계산에는 double을 쓰지 않는다. 정수 나눗셈은 소수점 아래를 버린다.
        long fee = price * FEE_PERCENT / 100;

        // 제작자 몫은 70%를 따로 계산하지 않고 뺀다. 둘 다 버림하면 합이 가격보다 1 작아질 수 있다.
        return new PriceSplit(price - fee, fee);
    }

    /** 플랫폼 상품은 제작자가 없으므로 가격 전체가 플랫폼 몫이다. */
    public static PriceSplit ofPlatformProduct(long price) {
        return new PriceSplit(0, price);
    }
}
