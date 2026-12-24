package com.back.domain.shop.inventory.dto;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.purchase.entity.Purchase;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 인벤토리 한 줄. 내가 산 상품 하나다.
 *
 * @param purchaseId    구매 id
 * @param code          게임 스크립트가 상품을 부르는 이름 (예: CHECKPOINT)
 * @param price         산 시점의 가격. 나중에 상품 가격이 바뀌어도 그대로다.
 * @param purchasedAt   산 시각. 시간대(오프셋)를 붙여 내보낸다 (LedgerEntryDto와 같은 이유).
 * @param platform      플랫폼 상품이면 true. 게임 상품이면 false
 * @param gameAppId     어느 게임의 상품인지. 플랫폼 상품이면 null
 * @param gameTitle     그 게임의 제목. 플랫폼 상품이거나 게임을 찾을 수 없으면 null
 * @param gamePublished 그 게임이 지금 공개되어 있는지. 운영자가 내린 게임은 상세 화면이 404라서, 화면이 링크를 걸지 정할 때 쓴다.
 */
public record InventoryItemDto(
        long purchaseId,
        long productId,
        String code,
        String name,
        long price,
        OffsetDateTime purchasedAt,
        boolean platform,
        Long gameAppId,
        String gameTitle,
        boolean gamePublished
) {
    /**
     * @param gameApp 상품의 게임. 플랫폼 상품이거나 게임을 찾을 수 없으면 null
     */
    public InventoryItemDto(Purchase purchase, GameApp gameApp) {
        this(purchase, purchase.getProduct(), gameApp);
    }

    private InventoryItemDto(Purchase purchase, Product product, GameApp gameApp) {
        this(
                purchase.getId(),
                product.getId(),
                product.getCode(),
                product.getName(),
                purchase.getPrice(),
                // DB에는 서버 시간대의 시각으로 적혀 있으므로 같은 시간대로 읽는다.
                purchase.getCreatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime(),
                product.isPlatformProduct(),
                product.isPlatformProduct() ? null : product.getGameAppId(),
                gameApp == null ? null : gameApp.getTitle(),
                gameApp != null && gameApp.getStatus() == GameAppStatus.PUBLISHED
        );
    }
}
