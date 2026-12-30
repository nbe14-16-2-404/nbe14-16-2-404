package com.back.domain.wallet.payment.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.wallet.payment.entity.ChargePackage;
import com.back.domain.wallet.payment.entity.Payment;
import com.back.domain.wallet.payment.entity.PaymentStatus;
import com.back.domain.wallet.payment.repository.PaymentRepository;
import com.back.domain.wallet.payment.toss.TossClient;
import com.back.domain.wallet.payment.toss.TossPaymentNotFoundException;
import com.back.domain.wallet.payment.toss.TossRejectedException;
import com.back.domain.wallet.payment.toss.TossUnknownResultException;
import com.back.domain.wallet.wallet.service.WalletService;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 코인 충전. 주문을 만들고, 결제창을 거친 주문을 토스에서 승인받아 코인을 넣는다.
 * <p>
 * 승인은 세 단계로 나눈다.
 * 1. 주문의 주인과 금액을 확인한다.
 * 2. 토스 승인 API를 부른다 (트랜잭션 밖. 응답을 기다리는 동안 DB 연결을 붙잡지 않는다).
 * 3. 주문을 잠그고, 완료 표시와 코인 지급을 한 트랜잭션으로 처리한다.
 * 2와 3 사이에 서버가 꺼지면 주문은 READY로 남는다. 같은 값으로 승인을 다시 요청하면 토스가 처음 결과를 돌려줘 3부터 이어진다.
 * 처음 결과가 에러였으면 TossClient가 결제를 조회해 실제로 승인됐는지 확인한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final WalletService walletService;
    private final TossClient tossClient;

    // 같은 객체 안에서 this로 부르면 @Transactional이 적용되지 않아, 프록시를 거치려고 자기 자신을 받는다.
    @Lazy
    @Autowired
    private PaymentService self;

    /**
     * 충전 주문을 만든다. 금액과 코인은 서버가 정한 충전 상품의 값을 쓴다.
     *
     * @throws ServiceException 토스 키가 없으면 503-3
     */
    public Payment createOrder(Member member, ChargePackage chargePackage) {
        // 어차피 승인할 수 없으므로 결제창을 띄우기 전에 막는다.
        tossClient.requireConfigured();

        return paymentRepository.save(new Payment(member, chargePackage));
    }

    /**
     * 결제를 승인하고 코인을 넣는다. 이미 끝난 주문이면 코인을 다시 넣지 않고 그 주문을 돌려준다.
     * 트랜잭션 밖(컨트롤러)에서 부른다.
     *
     * @param amount 브라우저가 보낸 금액. 저장된 금액과 비교만 하고, 승인에는 저장된 금액을 쓴다.
     * @throws java.util.NoSuchElementException 없는 주문이면 (404-1)
     * @throws ServiceException 남의 주문이면 403-2, 금액이 다르면 400-10, 토스가 거절하거나 결제를 못 찾으면 400-11,
     *                          이미 실패한 주문이면 409-12, 토스 키가 없으면 503-3, 승인 결과를 모르면 503-4
     */
    public Payment confirm(Member member, String orderId, String paymentKey, long amount) {
        Payment payment = paymentRepository.findByOrderId(orderId).orElseThrow();

        if (payment.getMember().getId() != member.getId())
            throw new ServiceException("403-2", "본인의 주문이 아닙니다.");
        if (payment.getAmountKrw() != amount)
            throw new ServiceException("400-10", "결제 금액이 주문 금액과 다릅니다.");
        // 성공 페이지를 새로고침하면 같은 승인 요청이 다시 온다.
        if (payment.isDone()) return payment;
        if (payment.getStatus() == PaymentStatus.FAILED)
            throw new ServiceException("409-12", "이미 실패한 주문입니다. 새로 충전해 주세요.");

        // 돈이 나간 뒤에 실패할 일을 줄이려고, 지갑은 승인 전에 만들어 둔다.
        walletService.prepareForCharge(member.getId());

        try {
            tossClient.confirm(paymentKey, orderId, payment.getAmountKrw());
        } catch (TossRejectedException e) {
            self.failOrder(orderId);
            throw new ServiceException("400-11", "결제가 거절되었습니다: " + e.getMessage());
        } catch (TossPaymentNotFoundException e) {
            // 주문을 READY로 둔다. 앞선 승인이 응답만 끊긴 채 성공했다면, 올바른 paymentKey로 다시 승인할 수 있어야 한다.
            throw new ServiceException("400-11", "결제를 찾을 수 없습니다: " + e.getMessage());
        } catch (TossUnknownResultException e) {
            // 주문을 READY로 둔다. 돈이 나갔을 수 있으므로 사람이 찾아볼 수 있게 주문 번호를 남긴다.
            log.error("결제 승인 결과를 알 수 없음: 주문 {}, 회원 {}", orderId, member.getId(), e);
            throw new ServiceException("503-4", "결제 결과를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        }

        return self.completeOrder(orderId, paymentKey);
    }

    /** confirm 전용. 토스가 승인한 주문을 완료로 바꾸고 코인을 넣는다. 둘은 함께 커밋되거나 함께 롤백된다. */
    @Transactional
    public Payment completeOrder(String orderId, String paymentKey) {
        Payment payment = paymentRepository.findWithLockByOrderId(orderId).orElseThrow();
        // 잠근 뒤에 다시 확인한다. 동시에 온 승인 요청이 기다리는 사이 먼저 끝냈을 수 있다.
        if (payment.isDone()) return payment;

        payment.complete(paymentKey);
        walletService.charge(payment.getMember().getId(), payment.getCoins(), payment.getId());

        log.info("코인 충전: 주문 {}, 회원 {}, {}원 → {}코인",
                orderId, payment.getMember().getId(), payment.getAmountKrw(), payment.getCoins());

        return payment;
    }

    /** confirm 전용. 토스가 거절한 주문을 실패로 바꾼다. 그사이 다른 요청이 승인받았으면 그대로 둔다. */
    @Transactional
    public void failOrder(String orderId) {
        Payment payment = paymentRepository.findWithLockByOrderId(orderId).orElseThrow();
        if (!payment.isDone()) payment.fail();
    }
}
