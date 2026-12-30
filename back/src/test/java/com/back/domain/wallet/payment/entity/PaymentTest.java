package com.back.domain.wallet.payment.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 충전 주문의 금액과 상태 변화 테스트. DB를 쓰지 않으므로 회원은 넣지 않는다. */
class PaymentTest {
    @Test
    @DisplayName("주문은 충전 상품의 금액과 코인을 옮겨 적고 READY로 시작한다")
    void create() {
        Payment payment = new Payment(null, ChargePackage.KRW_1000);

        assertThat(payment.getAmountKrw()).isEqualTo(1_000);
        assertThat(payment.getCoins()).isEqualTo(100);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.READY);
        // 토스가 받는 주문 번호 형식
        assertThat(payment.getOrderId()).matches("[A-Za-z0-9_=-]{10,64}");
    }

    @Test
    @DisplayName("완료된 주문은 다시 완료하거나 실패로 바꿀 수 없다")
    void doneIsFinal() {
        Payment payment = new Payment(null, ChargePackage.KRW_1000);
        payment.complete("key");

        assertThat(payment.isDone()).isTrue();
        assertThat(payment.getPaymentKey()).isEqualTo("key");
        assertThatThrownBy(() -> payment.complete("key")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(payment::fail).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("거절된 뒤에 같은 주문이 승인되면 완료가 된다")
    void approvalWins() {
        Payment payment = new Payment(null, ChargePackage.KRW_1000);
        payment.fail();
        payment.complete("key");

        assertThat(payment.isDone()).isTrue();
    }
}
