package com.back.domain.wallet.payment.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 코인 충전 주문 한 건. 결제창을 띄우기 전에 만들어, 승인할 때 금액을 비교하는 기준으로 쓴다.
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uk_payment_order_id", columnNames = "order_id"))
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Payment extends BaseEntity {
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "member_id")
    private Member member;

    // 토스에 보내는 주문 번호. 순서대로 늘어나는 id를 쓰면 남의 주문 번호를 짐작할 수 있어 UUID를 쓴다.
    @Column(nullable = false, length = 64)
    private String orderId;

    // 주문한 시점의 금액과 코인. 나중에 ChargePackage가 바뀌어도 이 주문은 그대로여야 한다.
    @Column(nullable = false)
    private long amountKrw;

    @Column(nullable = false)
    private long coins;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    // 토스가 결제마다 붙이는 키. 승인이 끝나야 저장하므로 그전에는 null이다. 환불이나 조회에 쓴다.
    @Column(length = 200)
    private String paymentKey;

    /** 충전 주문을 만든다. 아직 결제되지 않은 READY 상태로 시작한다. */
    public Payment(Member member, ChargePackage chargePackage) {
        this.member = member;
        this.orderId = UUID.randomUUID().toString();
        this.amountKrw = chargePackage.getAmountKrw();
        this.coins = chargePackage.getCoins();
        this.status = PaymentStatus.READY;
    }

    /**
     * 승인이 끝난 주문으로 바꾼다. 코인 지급과 같은 트랜잭션에서 불러야 한다.
     * <p>
     * FAILED에서도 바꿀 수 있다. 같은 주문의 두 요청 중 하나가 거절된 뒤 다른 하나가 승인되면, 돈이 실제로 나간 승인이 맞다.
     */
    public void complete(String paymentKey) {
        requireNotDone();
        this.paymentKey = paymentKey;
        this.status = PaymentStatus.DONE;
    }

    /** 토스가 승인을 거절한 주문으로 바꾼다. 응답을 못 받은 경우에는 부르지 않는다. */
    public void fail() {
        requireNotDone();
        this.status = PaymentStatus.FAILED;
    }

    /** 승인되고 코인까지 지급한 주문인지 */
    public boolean isDone() {
        return status == PaymentStatus.DONE;
    }

    // 끝난 주문이 다시 바뀌면 코인이 두 번 지급될 수 있다. 서비스가 먼저 확인하므로, 여기 걸리면 코드 버그다.
    private void requireNotDone() {
        if (isDone()) throw new IllegalStateException("이미 끝난 주문입니다: " + orderId);
    }
}
