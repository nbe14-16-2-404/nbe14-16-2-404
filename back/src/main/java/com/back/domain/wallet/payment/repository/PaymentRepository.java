package com.back.domain.wallet.payment.repository;

import com.back.domain.wallet.payment.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

/** 충전 주문 저장소 */
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    /** 주문을 잠그지 않고 찾는다. 토스를 부르기 전에 주인과 금액을 확인할 때 쓴다. */
    Optional<Payment> findByOrderId(String orderId);

    // 같은 주문의 승인이 동시에 오면 둘 다 READY로 보고 코인을 두 번 줄 수 있어, 행을 잠그고 한 번에 하나씩 처리한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Payment> findWithLockByOrderId(String orderId);
}
