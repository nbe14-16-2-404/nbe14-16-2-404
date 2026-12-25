package com.back.domain.shop.product.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 상점 상품 목록 API 테스트.
 * <p>
 * 클래스에 @Transactional을 붙이지 않는다. 테스트 데이터를 만드는 구매(PurchaseService.purchase)와
 * 코인 지급(WalletService.grant)이 트랜잭션 안에서 부르면 실패하도록 막혀 있기 때문이다.
 * 만든 데이터는 @AfterEach에서 직접 지운다. 미리 들어 있는 상품이 있을 수 있어, 이 테스트가 만든 상품만 골라서 본다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class ApiV1ProductControllerTest {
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
    @DisplayName("플랫폼 상품과 공개된 게임의 상품이 나온다. 게임 상품에는 게임 번호와 제목이 붙는다")
    @WithUserDetails("user1")
    void list() throws Exception {
        Product platform = platformProduct("반짝 이름표", 5);
        GameApp game = publishedGame(seller, "코인 점프");
        Product gameItem = gameProduct(seller, game, "CHECKPOINT", "체크포인트 이용권", 30);

        String body = getAll();

        Map<String, Object> p = find(body, platform);
        assertThat(p).containsEntry("name", "반짝 이름표").containsEntry("price", 5)
                .containsEntry("platform", true).containsEntry("gameAppId", null).containsEntry("gameTitle", null)
                .containsEntry("owned", false).containsEntry("mine", false);

        Map<String, Object> g = find(body, gameItem);
        assertThat(g).containsEntry("code", "CHECKPOINT").containsEntry("name", "체크포인트 이용권")
                .containsEntry("price", 30).containsEntry("platform", false)
                .containsEntry("gameAppId", (int) game.getId()).containsEntry("gameTitle", "코인 점프")
                .containsEntry("owned", false).containsEntry("mine", false);
    }

    @Test
    @DisplayName("플랫폼 상품이 게임 상품보다 먼저, 그 안에서는 최근에 등록한 순으로 나온다")
    @WithUserDetails("user1")
    void order() throws Exception {
        GameApp game = publishedGame(seller, "게임");
        Product gameOld = gameProduct(seller, game, "OLD", "먼저 등록한 게임 상품", 10);
        Product platformOld = platformProduct("먼저 등록한 플랫폼 상품", 5);
        Product gameNew = gameProduct(seller, game, "NEW", "나중에 등록한 게임 상품", 10);
        Product platformNew = platformProduct("나중에 등록한 플랫폼 상품", 5);

        List<Integer> ids = JsonPath.read(getAll(), "$.data.content[*].id");
        List<Integer> mine = ids.stream().filter(id -> productIds.contains((long) id)).toList();

        assertThat(mine).containsExactly(
                (int) platformNew.getId(), (int) platformOld.getId(), (int) gameNew.getId(), (int) gameOld.getId());
    }

    @Test
    @DisplayName("발행 전인 게임과 운영자가 내린 게임의 상품은 나오지 않는다")
    @WithUserDetails("user1")
    void onlyPublishedGames() throws Exception {
        GameApp draft = gameAppService.createFromTemplate(seller, "발행 전 게임", "", "word-chain");
        gameIds.add(draft.getId());
        Product draftItem = gameProduct(seller, draft, "ITEM", "발행 전 게임의 상품", 10);

        GameApp hidden = publishedGame(seller, "내려갈 게임");
        Product hiddenItem = gameProduct(seller, hidden, "ITEM", "내려간 게임의 상품", 10);
        gameAppService.hide(hidden.getId());

        Product shown = gameProduct(seller, publishedGame(seller, "공개 게임"), "ITEM", "공개 게임의 상품", 10);

        List<Integer> ids = JsonPath.read(getAll(), "$.data.content[*].id");

        assertThat(ids).contains((int) shown.getId())
                .doesNotContain((int) draftItem.getId(), (int) hiddenItem.getId());
    }

    @Test
    @DisplayName("내가 산 상품은 owned가 true이고, 다른 회원이 산 것은 내게 false다")
    @WithUserDetails("user1")
    void owned() throws Exception {
        Product bought = platformProduct("내가 산 상품", 5);
        Product othersBought = platformProduct("남이 산 상품", 5);
        Product notBought = gameProduct(seller, publishedGame(seller, "게임"), "ITEM", "안 산 상품", 10);
        buy(user1, bought);
        buy(user2, othersBought);

        String body = getAll();

        assertThat(find(body, bought)).containsEntry("owned", true);
        assertThat(find(body, othersBought)).containsEntry("owned", false);
        assertThat(find(body, notBought)).containsEntry("owned", false);
    }

    @Test
    @DisplayName("내 게임의 상품은 mine이 true다")
    @WithUserDetails("user1")
    void mine() throws Exception {
        Product myItem = gameProduct(user1, publishedGame(user1, "내 게임"), "ITEM", "내 상품", 10);
        Product othersItem = gameProduct(seller, publishedGame(seller, "남의 게임"), "ITEM", "남의 상품", 10);

        String body = getAll();

        assertThat(find(body, myItem)).containsEntry("mine", true);
        assertThat(find(body, othersItem)).containsEntry("mine", false);
    }

    @Test
    @DisplayName("쪽을 나눠 준다. page나 pageSize가 범위를 벗어나면 400-1")
    @WithUserDetails("user1")
    void paging() throws Exception {
        Product first = platformProduct("첫째", 5);
        Product second = platformProduct("둘째", 5);

        // 나중에 등록한 플랫폼 상품이 전체에서 맨 앞이다
        mvc.perform(get("/api/v1/products?page=1&pageSize=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(second.getId()))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(1));
        mvc.perform(get("/api/v1/products?page=2&pageSize=1"))
                .andExpect(jsonPath("$.data.content[0].id").value(first.getId()));

        for (String bad : List.of("page=0", "page=1001", "pageSize=0", "pageSize=101"))
            mvc.perform(get("/api/v1/products?" + bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("로그인하지 않으면 볼 수 없다 (401)")
    void needsLogin() throws Exception {
        mvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- 도우미

    /** 한 쪽에 모두 담기게 가장 크게 읽는다 */
    private String getAll() throws Exception {
        return mvc.perform(get("/api/v1/products?pageSize=100"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private Map<String, Object> find(String body, Product product) {
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.content[?(@.id == " + product.getId() + ")]");
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    /** owner가 만든, 발행한 게임 */
    private GameApp publishedGame(Member owner, String title) {
        GameApp game = gameAppService.createFromTemplate(owner, title, "", "word-chain");
        gameIds.add(game.getId());
        return gameAppService.publish(owner, game.getId());
    }

    private Product gameProduct(Member owner, GameApp game, String code, String name, long price) {
        Product product = productService.registerGameProduct(owner, game.getId(), code, name, price);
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
    private void buy(Member buyer, Product product) {
        walletService.grant(admin, buyer, product.getPrice(), "테스트 지급");
        purchaseService.purchase(buyer, product.getId(), "shop-key-" + (++keySeq));
    }
}
