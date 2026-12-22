package com.back.domain.wallet.wallet.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.ledger.entity.LedgerEntryType;
import com.back.domain.wallet.ledger.repository.LedgerEntryRepository;
import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.domain.wallet.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 운영자 코인 지급 API 테스트.
 * <p>
 * 지갑은 첫 지급 때 새 트랜잭션(REQUIRES_NEW)으로 만들어 커밋하므로, 테스트 트랜잭션을 롤백해도 지갑 행(잔액 0)은 남는다.
 * 그래서 테스트마다 새 회원을 만들어 다른 테스트의 지갑과 섞이지 않게 한다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiV1AdmWalletControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    MemberService memberService;
    @Autowired
    WalletService walletService;
    @Autowired
    LedgerEntryRepository ledgerEntryRepository;

    Member member;

    @BeforeEach
    void setUp() {
        member = memberService.join("wallet" + System.nanoTime(), "1234", "지갑회원");
    }

    ResultActions grant(long memberId, String body) throws Exception {
        return mvc.perform(post("/api/v1/adm/members/%d/coin-grants".formatted(memberId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    Wallet wallet() {
        return walletService.findByMember(member).orElseThrow();
    }

    @Test
    @DisplayName("지급: 201-1과 지급 후 잔액을 돌려주고, 원장에 지급한 운영자·사유가 담긴 GRANT 한 줄이 남는다")
    @WithUserDetails("admin")
    void t1() throws Exception {
        grant(member.getId(), """
                {"amount": 100, "memo": "  이벤트 보상  "}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.ownerType").value("MEMBER"))
                .andExpect(jsonPath("$.data.ownerId").value(member.getId()))
                .andExpect(jsonPath("$.data.balance").value(100));

        List<LedgerEntry> entries = walletService.findEntries(wallet());
        assertThat(entries).hasSize(1);

        LedgerEntry entry = entries.getFirst();
        assertThat(entry.getType()).isEqualTo(LedgerEntryType.GRANT);
        assertThat(entry.getAmount()).isEqualTo(100);
        assertThat(entry.getBalanceAfter()).isEqualTo(100);
        assertThat(entry.getRefId()).isEqualTo(memberService.findByUsername("admin").orElseThrow().getId());
        // 앞뒤 공백은 지우고 저장한다.
        assertThat(entry.getMemo()).isEqualTo("이벤트 보상");
    }

    @Test
    @DisplayName("여러 번 지급하면 잔액이 쌓이고, 잔액은 언제나 원장 금액의 합과 같다")
    @WithUserDetails("admin")
    void t2() throws Exception {
        grant(member.getId(), "{\"amount\": 100, \"memo\": \"첫 지급\"}").andExpect(status().isCreated());
        grant(member.getId(), "{\"amount\": 50, \"memo\": \"두 번째 지급\"}")
                .andExpect(jsonPath("$.data.balance").value(150));

        Wallet wallet = wallet();
        assertThat(wallet.getBalance()).isEqualTo(150);
        assertThat(ledgerEntryRepository.sumAmountByWallet(wallet)).isEqualTo(wallet.getBalance());

        // 최신 순이다. 줄마다 그때의 잔액이 남는다.
        assertThat(walletService.findEntries(wallet))
                .extracting(LedgerEntry::getBalanceAfter)
                .containsExactly(150L, 100L);
    }

    @Test
    @DisplayName("운영자가 아니면 지급할 수 없다 (403-1), 지갑도 생기지 않는다")
    @WithUserDetails("user1")
    void t3() throws Exception {
        grant(member.getId(), "{\"amount\": 100, \"memo\": \"셀프 지급\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-1"));

        assertThat(walletService.findByMember(member)).isEmpty();
    }

    @Test
    @DisplayName("없는 회원이면 404-1")
    @WithUserDetails("admin")
    void t4() throws Exception {
        grant(999_999_999L, "{\"amount\": 100, \"memo\": \"없는 회원\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("금액이 0 이하이거나 한 번 한도를 넘거나, 사유가 비어 있으면 400-1이고 지갑이 생기지 않는다")
    @WithUserDetails("admin")
    void t5() throws Exception {
        for (String body : List.of(
                "{\"amount\": 0, \"memo\": \"영\"}",
                "{\"amount\": -100, \"memo\": \"음수로 회수\"}",
                "{\"amount\": %d, \"memo\": \"한도 초과\"}".formatted(ApiV1AdmWalletController.MAX_GRANT_AMOUNT + 1),
                "{\"amount\": 100, \"memo\": \"   \"}",
                "{\"amount\": 100}"
        )) {
            grant(member.getId(), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
        }

        assertThat(walletService.findByMember(member)).isEmpty();
    }
}
