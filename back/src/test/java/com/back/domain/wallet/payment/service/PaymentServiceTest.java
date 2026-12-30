package com.back.domain.wallet.payment.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.wallet.payment.entity.ChargePackage;
import com.back.domain.wallet.payment.entity.Payment;
import com.back.domain.wallet.payment.entity.PaymentStatus;
import com.back.domain.wallet.payment.repository.PaymentRepository;
import com.back.domain.wallet.payment.toss.TossClient;
import com.back.domain.wallet.payment.toss.TossPaymentNotFoundException;
import com.back.domain.wallet.payment.toss.TossRejectedException;
import com.back.domain.wallet.payment.toss.TossUnknownResultException;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 충전 승인과 동시성 테스트. 토스는 가짜로 바꾼다.
 * <p>
 * 서비스가 스스로 커밋해야 하므로 @Transactional을 붙이지 않는다. 만든 데이터는 @AfterEach에서 직접 지운다.
 */
@ActiveProfiles("test")
@SpringBootTest
class PaymentServiceTest {
    @Autowired
    PaymentService paymentService;
    @Autowired
    PaymentRepository paymentRepository;
    @Autowired
    MemberService memberService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    TransactionTemplate transactionTemplate;
    @MockitoBean
    TossClient tossClient;

    Member member;
    Member other;
    String orderId;

    @BeforeEach
    void setUp() {
        member = memberService.join("payer" + System.nanoTime(), "1234", "충전회원");
        other = memberService.join("other" + System.nanoTime(), "1234", "다른회원");
        orderId = paymentService.createOrder(member, ChargePackage.KRW_1000).getOrderId();
    }

    @AfterEach
    void cleanUp() {
        // 커넥션 풀의 auto-commit이 꺼져 있어, 트랜잭션으로 감싸야 지운 것이 커밋된다.
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("delete from payment where member_id = ?", member.getId());
            jdbcTemplate.update(
                    "delete from ledger_entry where wallet_id in (select id from wallet where owner_type = 'MEMBER' and owner_id = ?)",
                    member.getId());
            jdbcTemplate.update("delete from wallet where owner_type = 'MEMBER' and owner_id = ?", member.getId());
        });
        memberRepository.deleteById(member.getId());
        memberRepository.deleteById(other.getId());
    }

    @Test
    @DisplayName("승인되면 코인이 들어오고 원장에 CHARGE가 남는다. 토스는 트랜잭션 밖에서 부른다")
    void confirm() {
        willAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).given(tossClient).confirm("key", orderId, 1_000);

        Payment payment = paymentService.confirm(member, orderId, "key", 1_000);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.DONE);
        assertThat(status()).isEqualTo(PaymentStatus.DONE);
        assertThat(charges()).containsExactly(100L);
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    @DisplayName("같은 승인을 다시 요청하면 토스를 부르지 않고 코인도 다시 넣지 않는다")
    void confirmTwice() {
        paymentService.confirm(member, orderId, "key", 1_000);
        Payment again = paymentService.confirm(member, orderId, "key", 1_000);

        assertThat(again.isDone()).isTrue();
        assertThat(charges()).containsExactly(100L);
        verify(tossClient, times(1)).confirm(any(), any(), anyLong());
    }

    @Test
    @DisplayName("같은 주문의 승인이 동시에 와서 둘 다 토스를 통과해도 코인은 한 번만 들어온다")
    void confirmTogether() throws Exception {
        // 두 요청이 모두 READY를 보고 토스까지 온 다음 함께 지나가게 한다. 먼저 끝난 요청이 있으면 잠금을 시험할 수 없다.
        CyclicBarrier barrier = new CyclicBarrier(2);
        willAnswer(invocation -> {
            barrier.await(10, TimeUnit.SECONDS);
            return null;
        }).given(tossClient).confirm(any(), any(), anyLong());

        List<Future<Payment>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (int i = 0; i < 2; i++)
                futures.add(executor.submit(() -> paymentService.confirm(member, orderId, "key", 1_000)));
        }

        for (Future<Payment> future : futures) assertThat(future.get().isDone()).isTrue();
        assertThat(charges()).containsExactly(100L);
        assertThat(balance()).isEqualTo(100);
    }

    @Test
    @DisplayName("금액이 다르면 400-10, 남의 주문이면 403-2, 없는 주문이면 404로 거절하고 토스를 부르지 않는다")
    void invalidRequest() {
        assertResultCode(() -> paymentService.confirm(member, orderId, "key", 10), "400-10");
        assertResultCode(() -> paymentService.confirm(other, orderId, "key", 1_000), "403-2");
        assertThatThrownBy(() -> paymentService.confirm(member, "no-such-order", "key", 1_000))
                .isInstanceOf(NoSuchElementException.class);

        verify(tossClient, never()).confirm(any(), any(), anyLong());
        assertThat(status()).isEqualTo(PaymentStatus.READY);
    }

    @Test
    @DisplayName("토스가 거절하면 400-11과 함께 주문이 실패로 끝나고, 다시 승인하려고 하면 409-12다")
    void rejected() {
        willThrow(new TossRejectedException("한도 초과")).given(tossClient).confirm(any(), any(), anyLong());

        assertResultCode(() -> paymentService.confirm(member, orderId, "key", 1_000), "400-11");
        assertThat(status()).isEqualTo(PaymentStatus.FAILED);
        assertResultCode(() -> paymentService.confirm(member, orderId, "key", 1_000), "409-12");
        assertThat(charges()).isEmpty();
    }

    @Test
    @DisplayName("승인 결과를 모르면 503-4로 알리고 주문을 READY로 남겨, 다시 요청하면 충전된다")
    void unknownThenRetry() {
        willThrow(new TossUnknownResultException("시간 초과", null)).given(tossClient).confirm(any(), any(), anyLong());

        assertResultCode(() -> paymentService.confirm(member, orderId, "key", 1_000), "503-4");
        assertThat(status()).isEqualTo(PaymentStatus.READY);
        assertThat(charges()).isEmpty();

        willDoNothing().given(tossClient).confirm(any(), any(), anyLong());
        paymentService.confirm(member, orderId, "key", 1_000);
        assertThat(charges()).containsExactly(100L);
    }

    @Test
    @DisplayName("결과를 모르는 주문에 잘못된 paymentKey가 와도 실패로 끝내지 않아, 올바른 키로 다시 요청하면 충전된다")
    void unknownThenWrongKeyThenRetry() {
        willThrow(new TossUnknownResultException("시간 초과", null))
                .willDoNothing()
                .given(tossClient).confirm(eq("key"), any(), anyLong());
        willThrow(new TossPaymentNotFoundException("존재하지 않는 결제 정보 입니다."))
                .given(tossClient).confirm(eq("wrongKey"), any(), anyLong());

        assertResultCode(() -> paymentService.confirm(member, orderId, "key", 1_000), "503-4");
        assertResultCode(() -> paymentService.confirm(member, orderId, "wrongKey", 1_000), "400-11");
        assertThat(status()).isEqualTo(PaymentStatus.READY);

        paymentService.confirm(member, orderId, "key", 1_000);
        assertThat(status()).isEqualTo(PaymentStatus.DONE);
        assertThat(charges()).containsExactly(100L);
    }

    // ---------------------------------------------------------------- 도우미

    /** DB에 저장된 주문 상태 */
    private PaymentStatus status() {
        return paymentRepository.findByOrderId(orderId).orElseThrow().getStatus();
    }

    /** 회원 원장의 충전 금액들 */
    private List<Long> charges() {
        return jdbcTemplate.queryForList("""
                select e.amount from ledger_entry e join wallet w on w.id = e.wallet_id
                where w.owner_type = 'MEMBER' and w.owner_id = ? and e.type = 'CHARGE'
                """, Long.class, member.getId());
    }

    /** 회원 지갑의 잔액 */
    private long balance() {
        return jdbcTemplate.queryForObject(
                "select balance from wallet where owner_type = 'MEMBER' and owner_id = ?", Long.class, member.getId());
    }

    private static void assertResultCode(Runnable action, String resultCode) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ServiceException.class,
                e -> assertThat(e.getRsData().resultCode()).isEqualTo(resultCode));
    }
}
