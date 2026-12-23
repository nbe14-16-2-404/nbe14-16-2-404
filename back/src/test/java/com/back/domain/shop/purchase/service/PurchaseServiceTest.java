package com.back.domain.shop.purchase.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.domain.shop.purchase.entity.Purchase;
import com.back.domain.wallet.wallet.service.WalletService;
import com.back.global.exception.ServiceException;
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
import java.util.NoSuchElementException;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 구매 트랜잭션과 동시성 테스트.
 * <p>
 * 여러 스레드가 각자 커밋해야 하므로 @Transactional을 붙이지 않는다. 만든 데이터는 @AfterEach에서 직접 지운다.
 */
@ActiveProfiles("test")
@SpringBootTest
class PurchaseServiceTest {
    static final int THREADS = 20;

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
    Member buyer;
    Member seller;
    final List<Long> gameIds = new ArrayList<>();
    final List<Long> productIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        admin = memberService.findByUsername("admin").orElseThrow();
        buyer = memberService.join("buyer" + System.nanoTime(), "1234", "구매자");
        seller = memberService.join("seller" + System.nanoTime(), "1234", "제작자");
    }

    @AfterEach
    void cleanUp() {
        // 커넥션 풀의 auto-commit이 꺼져 있어, 트랜잭션으로 감싸야 지운 것이 커밋된다.
        transactionTemplate.executeWithoutResult(status -> {
            for (Member member : List.of(buyer, seller))
                jdbcTemplate.update("delete from purchase where buyer_id = ?", member.getId());
            for (Long id : productIds) jdbcTemplate.update("delete from product where id = ?", id);
            for (Long id : gameIds) {
                jdbcTemplate.update(
                        "delete from game_allowed_host where game_version_id in (select id from game_version where game_app_id = ?)", id);
                jdbcTemplate.update("delete from game_version where game_app_id = ?", id);
                jdbcTemplate.update("delete from game_app where id = ?", id);
            }
            String testWallets = "(owner_type = 'PLATFORM' or owner_id in (?, ?))";
            jdbcTemplate.update(
                    "delete from ledger_entry where wallet_id in (select id from wallet where " + testWallets + ")",
                    buyer.getId(), seller.getId());
            jdbcTemplate.update("delete from wallet where " + testWallets, buyer.getId(), seller.getId());
        });
        memberRepository.deleteById(buyer.getId());
        memberRepository.deleteById(seller.getId());
    }

    @Test
    @DisplayName("50코인 상품을 사면 구매자 -50, 제작자 수익 +35, 플랫폼 +15가 기록되고 합이 0이다")
    void ledgerSumIsZero() {
        Product product = product(publishedGame(seller), "ITEM", 50);
        walletService.grant(admin, buyer, 100, "지급");

        Purchase purchase = purchaseService.purchase(buyer, product.getId(), "key");

        assertThat(jdbcTemplate.queryForList(
                "select amount from ledger_entry where type in ('PURCHASE', 'SALE', 'FEE') and ref_id = ? order by id",
                Long.class, purchase.getId()
        )).containsExactly(-50L, 35L, 15L);
        assertThat(balance("MEMBER", buyer.getId())).isEqualTo(50);
        assertThat(balance("EARNING", seller.getId())).isEqualTo(35);
        // 판매 수익은 쓸 수 있는 회원 지갑에 들어가지 않는다.
        assertThat(walletService.findByMember(seller)).isEmpty();
        assertBalancesMatchLedger();
    }

    @Test
    @DisplayName("플랫폼 상품은 가격 전체가 플랫폼 몫이다")
    void platformProduct() {
        Product product = productService.registerPlatformProduct("P" + System.nanoTime(), "플랫폼 상품", 50);
        productIds.add(product.getId());
        walletService.grant(admin, buyer, 50, "지급");

        purchaseService.purchase(buyer, product.getId(), "key");

        assertThat(balance("MEMBER", buyer.getId())).isZero();
        assertThat(balance("PLATFORM", 0)).isEqualTo(50);
        assertBalancesMatchLedger();
    }

    @Test
    @DisplayName("잔액이 부족하면 400-8이고, 구매도 원장도 남지 않는다")
    void notEnoughCoins() {
        Product product = product(publishedGame(seller), "ITEM", 50);

        assertResultCode(() -> purchaseService.purchase(buyer, product.getId(), "key"), "400-8");

        assertThat(purchaseCount()).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from ledger_entry where type in ('PURCHASE', 'SALE', 'FEE')", Long.class)).isZero();
    }

    @Test
    @DisplayName("이미 가진 상품은 409-10, 다른 상품에 쓴 키는 409-9, 공개되지 않은 게임의 상품은 404로 거절한다")
    void rejected() {
        GameApp game = publishedGame(seller);
        Product first = product(game, "FIRST", 10);
        Product second = product(game, "SECOND", 10);
        GameApp draft = draftGame(seller);
        Product hidden = product(draft, "HIDDEN", 10);
        walletService.grant(admin, buyer, 100, "지급");
        purchaseService.purchase(buyer, first.getId(), "key");

        assertResultCode(() -> purchaseService.purchase(buyer, first.getId(), "new-key"), "409-10");
        assertResultCode(() -> purchaseService.purchase(buyer, second.getId(), "key"), "409-9");
        assertThatThrownBy(() -> purchaseService.purchase(buyer, hidden.getId(), "other"))
                .isInstanceOf(NoSuchElementException.class);

        assertThat(balance("MEMBER", buyer.getId())).isEqualTo(90);
    }

    @Test
    @DisplayName("지갑 잠금을 기다리는 사이 게임이 비공개로 바뀌면 404로 거절하고, 코인이 빠지지 않는다")
    void hiddenWhileWaiting() {
        GameApp staleGame = publishedGame(seller);
        Product product = product(staleGame, "ITEM", 50);
        walletService.grant(admin, buyer, 100, "지급");
        walletService.prepareForPurchase(buyer.getId(), seller.getId());

        // 구매가 게임을 읽은 뒤, 지갑을 잠그기 전에 비공개 처리가 커밋된 상황.
        // 스레드로 순서를 맞추는 대신, 비공개 전에 읽어 둔 객체를 그대로 넘겨 항상 같은 결과가 나오게 한다.
        gameAppService.hide(staleGame.getId());
        assertThat(staleGame.getStatus()).isEqualTo(GameAppStatus.PUBLISHED);

        assertThatThrownBy(() -> purchaseService.purchaseWithWallets(buyer, product, staleGame, "key"))
                .isInstanceOf(NoSuchElementException.class);

        assertThat(purchaseCount()).isZero();
        assertThat(balance("MEMBER", buyer.getId())).isEqualTo(100);
    }

    @Test
    @DisplayName("자기 게임의 상품은 403-6으로 거절하고, 코인이 수익으로 바뀌지 않는다")
    void ownProduct() {
        Product product = product(publishedGame(seller), "ITEM", 50);
        walletService.grant(admin, seller, 100, "지급");

        assertResultCode(() -> purchaseService.purchase(seller, product.getId(), "key"), "403-6");

        assertThat(balance("MEMBER", seller.getId())).isEqualTo(100);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from wallet where owner_type = 'EARNING' and owner_id = ?", Long.class, seller.getId()
        )).isZero();
    }

    @Test
    @DisplayName("수수료가 0이 되는 3코인 상품도 살 수 있고, 원장에는 -3과 +3 두 줄만 남는다")
    void zeroFee() {
        Product product = product(publishedGame(seller), "ITEM", 3);
        walletService.grant(admin, buyer, 3, "지급");

        Purchase purchase = purchaseService.purchase(buyer, product.getId(), "key");

        assertThat(jdbcTemplate.queryForList(
                "select amount from ledger_entry where type in ('PURCHASE', 'SALE', 'FEE') and ref_id = ? order by id",
                Long.class, purchase.getId()
        )).containsExactly(-3L, 3L);
        assertBalancesMatchLedger();
    }

    @Test
    @DisplayName("서로 다른 상품 100건을 동시에 사도, 잔액만큼(60건)만 성공하고 잔액이 원장의 합과 같다")
    void concurrentPurchases() throws Exception {
        GameApp game = publishedGame(seller);
        List<Callable<Purchase>> tasks = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            Product product = product(game, "ITEM_" + i, 10);
            String key = "key-" + i;
            tasks.add(() -> purchaseService.purchase(buyer, product.getId(), key));
        }
        walletService.grant(admin, buyer, 600, "지급");

        int succeeded = 0;
        for (Future<Purchase> future : runTogether(tasks)) {
            try {
                future.get();
                succeeded++;
            } catch (ExecutionException e) {
                // 잔액 부족 말고 다른 이유로 실패하면 안 된다.
                assertThat(e.getCause()).isInstanceOf(ServiceException.class);
                assertThat(((ServiceException) e.getCause()).getRsData().resultCode()).isEqualTo("400-8");
            }
        }

        assertThat(succeeded).isEqualTo(60);
        assertThat(purchaseCount()).isEqualTo(60);
        assertThat(balance("MEMBER", buyer.getId())).isZero();
        assertThat(balance("EARNING", seller.getId())).isEqualTo(60 * 7);
        assertThat(balance("PLATFORM", 0)).isEqualTo(60 * 3);
        assertBalancesMatchLedger();
    }

    @Test
    @DisplayName("같은 멱등성 키로 동시에 20번 요청해도 한 번만 처리하고, 모두 같은 구매를 받는다")
    void sameKey() throws Exception {
        Product product = product(publishedGame(seller), "ITEM", 50);
        walletService.grant(admin, buyer, 1000, "지급");
        List<Callable<Purchase>> tasks = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) tasks.add(() -> purchaseService.purchase(buyer, product.getId(), "key"));

        List<Long> ids = new ArrayList<>();
        for (Future<Purchase> future : runTogether(tasks)) ids.add(future.get().getId());

        assertThat(ids).hasSize(THREADS).containsOnly(ids.getFirst());
        assertThat(purchaseCount()).isEqualTo(1);
        assertThat(balance("MEMBER", buyer.getId())).isEqualTo(950);
    }

    @Test
    @DisplayName("두 회원이 서로의 상품을 동시에 사도 교착 상태 없이 모두 성공한다")
    void buyFromEachOther() throws Exception {
        GameApp sellerGame = publishedGame(seller);
        GameApp buyerGame = publishedGame(buyer);
        List<Callable<Purchase>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Product sellerProduct = product(sellerGame, "ITEM_" + i, 10);
            Product buyerProduct = product(buyerGame, "ITEM_" + i, 10);
            String key = "key-" + i;
            tasks.add(() -> purchaseService.purchase(buyer, sellerProduct.getId(), key));
            tasks.add(() -> purchaseService.purchase(seller, buyerProduct.getId(), key));
        }
        walletService.grant(admin, buyer, 100, "지급");
        walletService.grant(admin, seller, 100, "지급");

        for (Future<Purchase> future : runTogether(tasks)) future.get();

        assertThat(balance("MEMBER", buyer.getId())).isZero();
        assertThat(balance("MEMBER", seller.getId())).isZero();
        assertThat(balance("EARNING", buyer.getId())).isEqualTo(70);
        assertThat(balance("EARNING", seller.getId())).isEqualTo(70);
        assertBalancesMatchLedger();
    }

    // ---------------------------------------------------------------- 도우미

    /** 발행하지 않은 게임을 만든다. */
    private GameApp draftGame(Member owner) {
        GameApp game = gameAppService.createFromTemplate(owner, "구매 테스트", "", "word-chain");
        gameIds.add(game.getId());
        return game;
    }

    /** 발행한 게임을 만든다. */
    private GameApp publishedGame(Member owner) {
        return gameAppService.publish(owner, draftGame(owner).getId());
    }

    /** 게임 주인으로 상품을 등록한다. */
    private Product product(GameApp game, String code, long price) {
        Product product = productService.registerGameProduct(game.getOwner(), game.getId(), code, code, price);
        productIds.add(product.getId());
        return product;
    }

    /** 스레드 THREADS개가 한꺼번에 출발해 작업을 나눠 처리하게 한다. */
    private <T> List<Future<T>> runTogether(List<Callable<T>> tasks) {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();

        // try 블록이 끝날 때 executor가 모든 작업을 기다린다.
        try (ExecutorService executor = Executors.newFixedThreadPool(THREADS)) {
            for (Callable<T> task : tasks) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
        }

        return futures;
    }

    private long balance(String ownerType, long ownerId) {
        return jdbcTemplate.queryForObject(
                "select balance from wallet where owner_type = ? and owner_id = ?", Long.class, ownerType, ownerId);
    }

    private long purchaseCount() {
        return jdbcTemplate.queryForObject(
                "select count(*) from purchase where buyer_id = ?", Long.class, buyer.getId());
    }

    /** 잔액이 자기 원장의 합과 다른 지갑이 하나도 없어야 한다. */
    private void assertBalancesMatchLedger() {
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from wallet w
                where w.balance <> (select coalesce(sum(e.amount), 0) from ledger_entry e where e.wallet_id = w.id)
                """, Long.class)).isZero();
    }

    private void assertResultCode(Runnable action, String resultCode) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(ServiceException.class,
                        e -> assertThat(e.getRsData().resultCode()).isEqualTo(resultCode));
    }
}
