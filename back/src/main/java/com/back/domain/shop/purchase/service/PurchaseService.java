package com.back.domain.shop.purchase.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import com.back.domain.shop.purchase.entity.PriceSplit;
import com.back.domain.shop.purchase.entity.Purchase;
import com.back.domain.shop.purchase.event.ProductPurchasedEvent;
import com.back.domain.shop.purchase.repository.PurchaseRepository;
import com.back.domain.wallet.wallet.service.WalletService;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * 어의코인으로 상품을 사는 서비스.
 * <p>
 * 지갑 만들기는 트랜잭션 밖에서, 구매는 트랜잭션 하나에서 한다. 나누는 이유는 WalletService 클래스 주석에 있다.
 */
@Service
@RequiredArgsConstructor
public class PurchaseService {
    private final PurchaseRepository purchaseRepository;
    private final ProductRepository productRepository;
    private final GameAppRepository gameAppRepository;
    private final WalletService walletService;
    private final ApplicationEventPublisher eventPublisher;

    // 같은 객체 안에서 this로 부르면 @Transactional이 적용되지 않아서, 프록시를 거치려고 자기 자신을 받는다.
    @Lazy
    @Autowired
    private PurchaseService self;

    /**
     * 상품을 산다. 트랜잭션 밖(컨트롤러)에서 부른다.
     * 같은 멱등성 키로 다시 부르면 코인을 또 쓰지 않고 처음 구매를 돌려준다.
     *
     * @throws NoSuchElementException 없는 상품이거나, 공개되지 않은 게임의 상품이면 (404-1로 응답)
     * @throws ServiceException       잔액이 부족하면 400-8, 자기 게임의 상품이면 403-6,
     *                                다른 상품을 살 때 쓴 멱등성 키면 409-9, 이미 가진 상품이면 409-10
     */
    public Purchase purchase(Member buyer, long productId, String idempotencyKey) {
        Product product = productRepository.findById(productId).orElseThrow();
        // 플랫폼 상품에는 게임이 없다.
        GameApp gameApp = product.isPlatformProduct()
                ? null
                : gameAppRepository.findById(product.getGameAppId()).orElseThrow();

        // 자기 상품을 사면 쓰기만 할 수 있는 코인(운영자 지급 등)의 70%가 정산받을 수 있는 수익으로 바뀐다.
        if (gameApp != null && gameApp.getOwner().getId() == buyer.getId())
            throw new ServiceException("403-6", "자기 게임의 상품은 살 수 없습니다.");

        walletService.prepareForPurchase(buyer.getId(), gameApp == null ? null : gameApp.getOwner().getId());

        return self.purchaseWithWallets(buyer, product, gameApp, idempotencyKey);
    }

    /** purchase 전용. 지갑이 모두 있어야 한다. 중간에 실패하면 구매와 원장이 함께 롤백된다. */
    @Transactional
    public Purchase purchaseWithWallets(Member buyer, Product product, GameApp gameApp, String idempotencyKey) {
        // 아래 확인보다 먼저 잠근다. 나중에 잠그면 동시에 온 두 요청이 모두 "구매한 적 없음"으로 통과한다.
        walletService.lockMemberWallet(buyer.getId());

        // 다른 확인보다 먼저 본다. 이미 성공한 요청의 재전송에는 "이미 가진 상품" 대신 처음 결과를 돌려줘야 한다.
        Optional<Purchase> previous =
                purchaseRepository.findByBuyerIdAndIdempotencyKey(buyer.getId(), idempotencyKey);
        if (previous.isPresent()) {
            if (previous.get().getProduct().getId() != product.getId())
                throw new ServiceException("409-9", "다른 상품을 살 때 쓴 멱등성 키입니다.");

            return previous.get();
        }

        // 발행 전이거나 비공개인 게임은 없는 게임처럼 응답한다 (GameAppService.findPublished와 같은 방식).
        // 지갑 잠금을 기다리는 사이 운영자가 비공개로 바꿨을 수 있어서, 받은 gameApp의 상태를 쓰지 않고 다시 읽는다.
        // 게임 행은 잠그지 않는다. 다시 읽은 직후의 비공개는 비공개 직전에 산 것과 같고, 잠그면 제작자의 저장·발행이 구매를 기다린다.
        if (gameApp != null
                && gameAppRepository.findById(gameApp.getId()).orElseThrow().getStatus() != GameAppStatus.PUBLISHED)
            throw new NoSuchElementException("공개된 게임의 상품이 아닙니다.");

        if (purchaseRepository.existsByBuyerIdAndProductId(buyer.getId(), product.getId()))
            throw new ServiceException("409-10", "이미 구매한 상품입니다.");

        // 원장의 refId에 구매 id를 적어야 하므로 구매를 먼저 저장한다.
        Purchase purchase = purchaseRepository.save(new Purchase(buyer, product, idempotencyKey));

        PriceSplit split = gameApp == null
                ? PriceSplit.ofPlatformProduct(purchase.getPrice())
                : PriceSplit.ofGameProduct(purchase.getPrice());
        walletService.payForPurchase(
                buyer.getId(),
                gameApp == null ? null : gameApp.getOwner().getId(),
                split.sellerAmount(),
                split.fee(),
                purchase.getId(),
                product.getName()
        );

        // 커밋된 뒤에 방 서버가 받아 스크립트에 알린다 (RoomManager). 재전송된 요청은 위에서 끝나므로 구매마다 한 번만 보낸다.
        if (gameApp != null)
            eventPublisher.publishEvent(new ProductPurchasedEvent(buyer.getId(), gameApp.getId(), product.getCode()));

        return purchase;
    }

    /** 회원이 가진 그 게임 상품의 코드. 방 서버가 회원이 들어올 때 읽어 스크립트에 넘긴다. */
    @Transactional(readOnly = true)
    public Set<String> findOwnedProductCodes(long memberId, long gameAppId) {
        return purchaseRepository.findProductCodes(memberId, gameAppId);
    }
}
