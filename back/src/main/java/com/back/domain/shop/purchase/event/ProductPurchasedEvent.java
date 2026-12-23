package com.back.domain.shop.purchase.event;

/** 회원이 게임 상품을 샀다. 방 서버가 그 회원이 있는 방의 스크립트에 알린다. */
public record ProductPurchasedEvent(long buyerId, long gameAppId, String productCode) {
}
