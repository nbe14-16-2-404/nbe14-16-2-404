package com.back.domain.wallet.payment.dto;

import com.back.domain.wallet.payment.entity.Payment;
import com.back.domain.wallet.payment.entity.PaymentStatus;

/**
 * 충전 주문 응답. 화면은 orderId와 amountKrw를 결제창에 넘긴다.
 *
 * @param amountKrw 결제할 금액 (원)
 * @param coins     받을 코인
 */
public record PaymentDto(String orderId, long amountKrw, long coins, PaymentStatus status) {
    public PaymentDto(Payment payment) {
        this(payment.getOrderId(), payment.getAmountKrw(), payment.getCoins(), payment.getStatus());
    }
}
