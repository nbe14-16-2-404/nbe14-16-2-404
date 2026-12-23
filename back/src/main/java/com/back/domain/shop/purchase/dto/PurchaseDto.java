package com.back.domain.shop.purchase.dto;

import com.back.domain.shop.purchase.entity.Purchase;

/**
 * 구매 응답. 구매자에게 보여 준다.
 *
 * @param price 산 시점의 가격
 */
public record PurchaseDto(long id, long productId, long price) {
    public PurchaseDto(Purchase purchase) {
        // 상품은 id만 읽는다. 다른 값은 트랜잭션이 끝난 뒤라 지연 로딩할 수 없다 (open-in-view: false).
        this(purchase.getId(), purchase.getProduct().getId(), purchase.getPrice());
    }
}
