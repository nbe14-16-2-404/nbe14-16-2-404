package com.back.domain.shop.product.dto;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.shop.product.entity.Product;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 상점 목록의 상품 한 개.
 *
 * @param platform  플랫폼 상품이면 true. 이때 gameAppId와 gameTitle은 null
 * @param gameTitle 상품이 속한 게임의 제목
 * @param owned     내가 이미 샀으면 true. 같은 상품은 한 번만 살 수 있다 (다시 사면 409-10)
 * @param mine      내 게임의 상품이면 true. 자기 상품은 살 수 없다 (사면 403-6)
 */
public record ShopProductDto(
        long id,
        String code,
        String name,
        long price,
        boolean platform,
        @Schema(nullable = true) Long gameAppId,
        @Schema(nullable = true) String gameTitle,
        boolean owned,
        boolean mine
) {
    /**
     * @param gameApp 상품이 속한 게임. 플랫폼 상품이면 null
     */
    public ShopProductDto(Product product, GameApp gameApp, boolean owned, long memberId) {
        this(
                product.getId(),
                product.getCode(),
                product.getName(),
                product.getPrice(),
                product.isPlatformProduct(),
                gameApp == null ? null : gameApp.getId(),
                gameApp == null ? null : gameApp.getTitle(),
                owned,
                // 주인은 id만 읽는다. id는 지연 로딩 없이 읽을 수 있다.
                gameApp != null && gameApp.getOwner().getId() == memberId
        );
    }
}
