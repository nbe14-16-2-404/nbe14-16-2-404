package com.back.domain.wallet.wallet.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.ledger.repository.LedgerEntryRepository;
import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.domain.wallet.wallet.service.WalletService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 내 잔액·거래 내역 API 테스트.
 * <p>
 * 클래스에 @Transactional을 붙이지 않는다. 테스트 데이터를 넣는 WalletService.grant가 트랜잭션 안에서 부르면
 * 실패하도록 막혀 있기 때문이다 (ApiV1AdmWalletControllerTest와 같은 이유).
 * 로그인은 미리 들어 있는 회원(user1, user2)으로 하고, 테스트가 만든 지갑·원장은 @AfterEach에서 직접 지운다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class ApiV1WalletControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    MemberService memberService;
    @Autowired
    WalletService walletService;
    @Autowired
    LedgerEntryRepository ledgerEntryRepository;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    TransactionTemplate transactionTemplate;

    Member admin;
    Member user1;
    Member user2;

    @BeforeEach
    void setUp() {
        admin = memberService.findByUsername("admin").orElseThrow();
        user1 = memberService.findByUsername("user1").orElseThrow();
        user2 = memberService.findByUsername("user2").orElseThrow();
    }

    @AfterEach
    void cleanUp() {
        // TransactionTemplate으로 감싸는 이유: 이 프로젝트는 커넥션 풀의 auto-commit을 꺼 두었다 (application.yaml).
        transactionTemplate.executeWithoutResult(status -> {
            for (Member member : new Member[]{user1, user2}) {
                jdbcTemplate.update(
                        "delete from ledger_entry where wallet_id in (select id from wallet where owner_type = 'MEMBER' and owner_id = ?)",
                        member.getId()
                );
                jdbcTemplate.update("delete from wallet where owner_type = 'MEMBER' and owner_id = ?", member.getId());
            }
        });
    }

    @Test
    @DisplayName("잔액: 아직 거래가 없는 회원은 잔액 0이고, 조회만으로 지갑이 만들어지지 않는다")
    @WithUserDetails("user1")
    void balanceWithoutWallet() throws Exception {
        mvc.perform(get("/api/v1/wallet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.ownerType").value("MEMBER"))
                .andExpect(jsonPath("$.data.ownerId").value(user1.getId()))
                .andExpect(jsonPath("$.data.balance").value(0));

        assertThat(walletService.findByMember(user1)).isEmpty();
    }

    @Test
    @DisplayName("잔액: 응답의 잔액은 원장 금액의 합과 같다")
    @WithUserDetails("user1")
    void balanceEqualsLedgerSum() throws Exception {
        walletService.grant(admin, user1, 100, "첫 지급");
        walletService.grant(admin, user1, 50, "두 번째 지급");

        Wallet wallet = walletService.findByMember(user1).orElseThrow();
        long ledgerSum = ledgerEntryRepository.sumAmountByWallet(wallet);
        assertThat(ledgerSum).isEqualTo(150);

        mvc.perform(get("/api/v1/wallet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(ledgerSum));
    }

    @Test
    @DisplayName("거래 내역: 최신 순으로, 종류·금액·거래 뒤 잔액이 나온다")
    @WithUserDetails("user1")
    void ledger() throws Exception {
        walletService.grant(admin, user1, 100, "첫 지급");
        walletService.grant(admin, user1, 50, "두 번째 지급");

        mvc.perform(get("/api/v1/wallet/ledger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].type").value("GRANT"))
                .andExpect(jsonPath("$.data.content[0].amount").value(50))
                .andExpect(jsonPath("$.data.content[0].balanceAfter").value(150))
                .andExpect(jsonPath("$.data.content[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data.content[1].amount").value(100))
                .andExpect(jsonPath("$.data.content[1].balanceAfter").value(100))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2));
    }

    @Test
    @DisplayName("거래 내역: 지급한 운영자의 회원 id(refId)와 운영자가 적은 사유(memo)는 응답에 없다")
    @WithUserDetails("user1")
    void ledgerHidesRefIdAndMemo() throws Exception {
        walletService.grant(admin, user1, 100, "운영자만 볼 사유");

        mvc.perform(get("/api/v1/wallet/ledger"))
                .andExpect(jsonPath("$.data.content[0].refId").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].memo").doesNotExist())
                .andExpect(content().string(not(containsString("refId"))))
                .andExpect(content().string(not(containsString("운영자만 볼 사유"))));
    }

    @Test
    @DisplayName("거래 내역: 거래 시각에 시간대가 붙고, 원장에 적힌 시각과 같은 순간이다")
    @WithUserDetails("user1")
    void ledgerCreatedAtHasOffset() throws Exception {
        walletService.grant(admin, user1, 100, "지급");

        LedgerEntry entry = walletService.findEntries(walletService.findByMember(user1).orElseThrow()).getFirst();

        String body = mvc.perform(get("/api/v1/wallet/ledger"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String createdAt = JsonPath.read(body, "$.data.content[0].createdAt");

        // 시간대가 없는 문자열("2027-01-01T12:00:00")이면 여기서 DateTimeParseException이 난다.
        OffsetDateTime parsed = OffsetDateTime.parse(createdAt);
        assertThat(parsed.toInstant())
                .isEqualTo(entry.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    @DisplayName("거래 내역: 쪽을 나눠 읽는다")
    @WithUserDetails("user1")
    void ledgerPaging() throws Exception {
        for (int i = 1; i <= 3; i++) walletService.grant(admin, user1, i, "지급 " + i);

        mvc.perform(get("/api/v1/wallet/ledger?page=2&pageSize=2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                // 최신 순이므로 2쪽에는 가장 먼저 받은 1코인이 남는다.
                .andExpect(jsonPath("$.data.content[0].amount").value(1))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(2))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));
    }

    @Test
    @DisplayName("거래 내역: 아직 거래가 없는 회원은 빈 목록이다")
    @WithUserDetails("user1")
    void ledgerWithoutWallet() throws Exception {
        mvc.perform(get("/api/v1/wallet/ledger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(0));
    }

    @Test
    @DisplayName("다른 회원의 잔액과 거래 내역은 보이지 않는다")
    @WithUserDetails("user2")
    void onlyMine() throws Exception {
        // 두 회원 모두 지갑과 원장이 있어야 한다. 한쪽에 지갑이 없으면 원장을 아예 조회하지 않아서,
        // 원장 조회에서 지갑 조건이 빠져도 테스트가 통과한다.
        walletService.grant(admin, user1, 100, "user1에게 지급");
        walletService.grant(admin, user2, 30, "user2에게 지급");

        mvc.perform(get("/api/v1/wallet"))
                .andExpect(jsonPath("$.data.ownerId").value(user2.getId()))
                .andExpect(jsonPath("$.data.balance").value(30));
        mvc.perform(get("/api/v1/wallet/ledger"))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].amount").value(30))
                .andExpect(jsonPath("$.data.content[0].balanceAfter").value(30))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(1));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("쪽 번호와 쪽 크기가 범위를 벗어나면 400-1")
    @ValueSource(strings = {"page=0", "page=1001", "pageSize=0", "pageSize=101"})
    @WithUserDetails("user1")
    void invalidPaging(String query) throws Exception {
        mvc.perform(get("/api/v1/wallet/ledger?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("로그인하지 않으면 볼 수 없다 (401)")
    void needsLogin() throws Exception {
        mvc.perform(get("/api/v1/wallet")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/wallet/ledger")).andExpect(status().isUnauthorized());
    }
}
