package com.back.domain.shop.purchase.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 가격 나누기 테스트. DB와 스프링 없이 계산만 확인한다. */
class PriceSplitTest {
    @ParameterizedTest(name = "{0}코인 → 제작자 {1}, 수수료 {2}")
    @DisplayName("게임 상품: 수수료 30%는 버림하고 나머지는 제작자 몫이라, 합이 항상 가격과 같다")
    @CsvSource({"50,35,15", "1,1,0", "99,70,29", "1000000,700000,300000"})
    void gameProduct(long price, long sellerAmount, long fee) {
        PriceSplit split = PriceSplit.ofGameProduct(price);

        assertThat(split).isEqualTo(new PriceSplit(sellerAmount, fee));
        assertThat(split.sellerAmount() + split.fee()).isEqualTo(price);
    }
}
