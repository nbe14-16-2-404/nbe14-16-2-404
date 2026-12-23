package com.back.domain.wallet.wallet.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.wallet.ledger.repository.LedgerEntryRepository;
import com.back.domain.wallet.wallet.entity.Wallet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 같은 회원에게 동시에 지급할 때 잔액이 덮어써지지 않는지, 트랜잭션 안에서 부르면 막히는지 본다.
 * <p>
 * 여러 스레드가 각자 트랜잭션을 커밋해야 하므로 테스트 클래스에 @Transactional을 붙이지 않는다.
 * (붙이면 테스트 스레드의 트랜잭션은 다른 스레드에서 보이지 않는다) 그래서 만든 데이터는 @AfterEach에서 직접 지운다.
 */
@ActiveProfiles("test")
@SpringBootTest
class WalletServiceConcurrencyTest {
    static final int THREADS = 10;
    static final long AMOUNT = 10;

    @Autowired
    WalletService walletService;
    @Autowired
    MemberService memberService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    LedgerEntryRepository ledgerEntryRepository;
    // 원장 저장소에는 삭제 메서드가 없으므로 테스트 데이터는 SQL로 지운다.
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    TransactionTemplate transactionTemplate;

    Member admin;
    Member member;

    @BeforeEach
    void setUp() {
        admin = memberService.findByUsername("admin").orElseThrow();
        member = memberService.join("concurrent" + System.nanoTime(), "1234", "동시지급");
    }

    @AfterEach
    void cleanUp() {
        // TransactionTemplate으로 감싸는 이유: 이 프로젝트는 커넥션 풀의 auto-commit을 꺼 두었다 (application.yaml).
        // 트랜잭션 없이 JdbcTemplate만 쓰면 지운 것이 커밋되지 않고, 연결을 풀에 돌려줄 때 롤백된다.
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update(
                    "delete from ledger_entry where wallet_id in (select id from wallet where owner_type = 'MEMBER' and owner_id = ?)",
                    member.getId()
            );
            jdbcTemplate.update("delete from wallet where owner_type = 'MEMBER' and owner_id = ?", member.getId());
        });
        memberRepository.deleteById(member.getId());
    }

    @Test
    @DisplayName("지갑이 없는 회원에게 10번 동시에 지급해도 모두 반영되고, 지갑은 하나만 생기며 잔액은 원장의 합과 같다")
    void t1() throws Exception {
        // 모든 스레드가 준비된 뒤 한꺼번에 출발시켜 실제로 겹치게 만든다.
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(THREADS)) {
            for (int i = 0; i < THREADS; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return walletService.grant(admin, member, AMOUNT, "동시 지급");
                }));
            }

            start.countDown();

            // 한 스레드라도 실패하면 get()이 그 예외를 던져 테스트가 실패한다.
            for (Future<?> future : futures) future.get();
        }

        Wallet wallet = walletService.findByMember(member).orElseThrow();
        assertThat(wallet.getBalance()).isEqualTo(THREADS * AMOUNT);
        assertThat(ledgerEntryRepository.sumAmountByWallet(wallet)).isEqualTo(wallet.getBalance());
        assertThat(walletService.findEntries(wallet)).hasSize(THREADS);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from wallet where owner_type = 'MEMBER' and owner_id = ?", Long.class, member.getId()
        )).isEqualTo(1);
    }

    @Test
    @DisplayName("트랜잭션 안에서 지급을 부르면 IllegalStateException으로 바로 실패하고, 지갑도 생기지 않는다")
    void t2() {
        // 규칙(트랜잭션 밖에서 부른다)을 어기면 운영에서 커넥션 풀이 멈추는 식으로 늦게 드러나므로, 바로 실패해야 한다.
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(
                status -> walletService.grant(admin, member, AMOUNT, "트랜잭션 안")
        )).isInstanceOf(IllegalStateException.class);

        assertThat(walletService.findByMember(member)).isEmpty();
    }
}
