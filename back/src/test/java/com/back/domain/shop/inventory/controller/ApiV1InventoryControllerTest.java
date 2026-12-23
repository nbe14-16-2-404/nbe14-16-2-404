package com.back.domain.shop.inventory.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.domain.shop.purchase.entity.Purchase;
import com.back.domain.shop.purchase.service.PurchaseService;
import com.back.domain.wallet.wallet.service.WalletService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 인벤토리 API 테스트.
 * <p>
 * 클래스에 @Transactional을 붙이지 않는다. 테스트 데이터를 만드는 구매(PurchaseService.purchase)와
 * 코인 지급(WalletService.grant)이 트랜잭션 안에서 부르면 실패하도록 막혀 있기 때문이다.
 * 로그인은 미리 들어 있는 회원(user1, user2)으로 하고, 만든 데이터는 @AfterEach에서 직접 지운다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class ApiV1InventoryControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    PurchaseService purchaseService;
    @Autowired
    ProductService productService;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    WalletService walletService;
    @Autowired
    MemberService memberService;
    @Autowired
    MemberRepository memberRepository;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    TransactionTemplate transactionTemplate;

    Member admin;
    Member user1;
    Member user2;
    Member seller;
    final List<Long> gameIds = new ArrayList<>();
    final List<Long> productIds = new ArrayList<>();
    int keySeq;

    @BeforeEach
    void setUp() {
        admin = memberService.findByUsername("admin").orElseThrow();
        user1 = memberService.findByUsername("user1").orElseThrow();
        user2 = memberService.findByUsername("user2").orElseThrow();
        seller = memberService.join("seller" + System.nanoTime(), "1234", "제작자");
    }

    @AfterEach
    void cleanUp() {
        // 커넥션 풀의 auto-commit이 꺼져 있어, 트랜잭션으로 감싸야 지운 것이 커밋된다.
        transactionTemplate.executeWithoutResult(status -> {
            for (Member member : List.of(user1, user2, seller))
                jdbcTemplate.update("delete from purchase where buyer_id = ?", member.getId());
            for (Long id : productIds) jdbcTemplate.update("delete from product where id = ?", id);
            for (Long id : gameIds) {
                jdbcTemplate.update(
                        "delete from game_allowed_host where game_version_id in (select id from game_version where game_app_id = ?)", id);
                jdbcTemplate.update("delete from game_version where game_app_id = ?", id);
                jdbcTemplate.update("delete from game_app where id = ?", id);
            }
            String testWallets = "(owner_type = 'PLATFORM' or owner_id in (?, ?, ?))";
            jdbcTemplate.update(
                    "delete from ledger_entry where wallet_id in (select id from wallet where " + testWallets + ")",
                    user1.getId(), user2.getId(), seller.getId());
            jdbcTemplate.update("delete from wallet where " + testWallets, user1.getId(), user2.getId(), seller.getId());
        });
        memberRepository.deleteById(seller.getId());
    }

    @Test
    @DisplayName("아직 산 것이 없으면 빈 목록이다. 등록만 되어 있고 사지 않은 상품은 나오지 않는다")
    @WithUserDetails("user1")
    void empty() throws Exception {
        gameProduct(publishedGame("게임"), "ITEM", "아이템", 10);

        mvc.perform(get("/api/v1/inventory"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("산 상품만 최근에 산 순으로 나오고, 게임 상품은 어느 게임 것인지 나온다")
    @WithUserDetails("user1")
    void boughtOnly() throws Exception {
        GameApp game = publishedGame("코인 점프");
        Product checkpoint = gameProduct(game, "CHECKPOINT", "체크포인트 이용권", 30);
        Product notBought = gameProduct(game, "SKIN", "스킨", 20);
        Product badge = platformProduct("이름표", 5);

        Purchase first = buy(user1, checkpoint);
        Purchase second = buy(user1, badge);

        mvc.perform(get("/api/v1/inventory"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                // 나중에 산 플랫폼 상품이 먼저 나온다. 게임 정보는 없다.
                .andExpect(jsonPath("$.data[0].purchaseId").value(second.getId()))
                .andExpect(jsonPath("$.data[0].productId").value(badge.getId()))
                .andExpect(jsonPath("$.data[0].name").value("이름표"))
                .andExpect(jsonPath("$.data[0].price").value(5))
                .andExpect(jsonPath("$.data[0].platform").value(true))
                .andExpect(jsonPath("$.data[0].gameAppId").isEmpty())
                .andExpect(jsonPath("$.data[0].gameTitle").isEmpty())
                .andExpect(jsonPath("$.data[0].gamePublished").value(false))
                // 게임 상품
                .andExpect(jsonPath("$.data[1].purchaseId").value(first.getId()))
                .andExpect(jsonPath("$.data[1].productId").value(checkpoint.getId()))
                .andExpect(jsonPath("$.data[1].code").value("CHECKPOINT"))
                .andExpect(jsonPath("$.data[1].name").value("체크포인트 이용권"))
                .andExpect(jsonPath("$.data[1].price").value(30))
                .andExpect(jsonPath("$.data[1].platform").value(false))
                .andExpect(jsonPath("$.data[1].gameAppId").value(game.getId()))
                .andExpect(jsonPath("$.data[1].gameTitle").value("코인 점프"))
                .andExpect(jsonPath("$.data[1].gamePublished").value(true))
                // 사지 않은 상품은 없다.
                .andExpect(jsonPath("$.data[?(@.productId == %d)]".formatted(notBought.getId())).isEmpty());
    }

    @Test
    @DisplayName("서로 다른 게임의 상품은 각자 자기 게임 제목이 나온다")
    @WithUserDetails("user1")
    void eachGameTitle() throws Exception {
        Product a = gameProduct(publishedGame("가 게임"), "ITEM", "가 아이템", 10);
        Product b = gameProduct(publishedGame("나 게임"), "ITEM", "나 아이템", 10);

        buy(user1, a);
        buy(user1, b);

        mvc.perform(get("/api/v1/inventory"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].name").value("나 아이템"))
                .andExpect(jsonPath("$.data[0].gameTitle").value("나 게임"))
                .andExpect(jsonPath("$.data[1].name").value("가 아이템"))
                .andExpect(jsonPath("$.data[1].gameTitle").value("가 게임"));
    }

    @Test
    @DisplayName("다른 회원이 산 상품은 보이지 않는다")
    @WithUserDetails("user2")
    void onlyMine() throws Exception {
        GameApp game = publishedGame("게임");
        Product mine = gameProduct(game, "MINE", "내 것", 10);
        Product others = gameProduct(game, "OTHERS", "남의 것", 10);

        // 두 회원 모두 구매가 있어야 한다. 한쪽이 비어 있으면 구매자 조건이 빠져도 테스트가 통과한다.
        buy(user1, others);
        buy(user2, mine);

        mvc.perform(get("/api/v1/inventory"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].productId").value(mine.getId()))
                .andExpect(jsonPath("$.data[0].name").value("내 것"));
    }

    @Test
    @DisplayName("산 뒤에 운영자가 게임을 내려도 상품은 그대로 보이고, 게임은 공개되지 않은 것으로 나온다")
    @WithUserDetails("user1")
    void hiddenGame() throws Exception {
        GameApp game = publishedGame("내려갈 게임");
        buy(user1, gameProduct(game, "ITEM", "아이템", 10));

        gameAppService.hide(game.getId());

        mvc.perform(get("/api/v1/inventory"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].gameAppId").value(game.getId()))
                .andExpect(jsonPath("$.data[0].gameTitle").value("내려갈 게임"))
                .andExpect(jsonPath("$.data[0].gamePublished").value(false));
    }

    @Test
    @DisplayName("산 시각에 시간대가 붙고, 구매에 적힌 시각과 같은 순간이다")
    @WithUserDetails("user1")
    void purchasedAtHasOffset() throws Exception {
        Purchase purchase = buy(user1, platformProduct("이름표", 5));

        String body = mvc.perform(get("/api/v1/inventory"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String purchasedAt = JsonPath.read(body, "$.data[0].purchasedAt");

        // DB에 실제로 적힌 시각과 비교한다. 메모리의 구매 객체는 나노초까지 있고 DB는 마이크로초로 반올림해 저장해서 서로 다르다.
        LocalDateTime saved = jdbcTemplate.queryForObject(
                "select created_at from purchase where id = ?", LocalDateTime.class, purchase.getId());

        // 시간대가 없는 문자열이면 여기서 DateTimeParseException이 난다.
        assertThat(OffsetDateTime.parse(purchasedAt).toInstant())
                .isEqualTo(saved.atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    @DisplayName("로그인하지 않으면 볼 수 없다 (401)")
    void needsLogin() throws Exception {
        mvc.perform(get("/api/v1/inventory")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- 도우미

    /** seller가 만든, 발행한 게임 */
    private GameApp publishedGame(String title) {
        GameApp game = gameAppService.createFromTemplate(seller, title, "", "word-chain");
        gameIds.add(game.getId());
        return gameAppService.publish(seller, game.getId());
    }

    private Product gameProduct(GameApp game, String code, String name, long price) {
        Product product = productService.registerGameProduct(seller, game.getId(), code, name, price);
        productIds.add(product.getId());
        return product;
    }

    /** 플랫폼 상품. 코드는 플랫폼 전체에서 하나뿐이어야 해서 테스트마다 다르게 만든다. */
    private Product platformProduct(String name, long price) {
        Product product = productService.registerPlatformProduct("T" + System.nanoTime(), name, price);
        productIds.add(product.getId());
        return product;
    }

    /** 코인을 지급하고 상품을 산다. */
    private Purchase buy(Member buyer, Product product) {
        walletService.grant(admin, buyer, product.getPrice(), "테스트 지급");
        return purchaseService.purchase(buyer, product.getId(), "key-" + (++keySeq));
    }
}
