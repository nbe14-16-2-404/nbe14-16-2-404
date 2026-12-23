package com.back.domain.shop.purchase.repository;

import com.back.domain.shop.purchase.entity.Purchase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.Set;

/** 구매 저장소. */
public interface PurchaseRepository extends JpaRepository<Purchase, Long> {
    /** 같은 요청으로 이미 처리한 구매를 찾는다. */
    Optional<Purchase> findByBuyerIdAndIdempotencyKey(long buyerId, String idempotencyKey);

    /** 회원이 이미 가진 상품인지 확인한다. */
    boolean existsByBuyerIdAndProductId(long buyerId, long productId);

    /** 회원이 가진 상품 중 그 게임의 것을 코드로 찾는다. */
    @Query("select p.product.code from Purchase p where p.buyer.id = :buyerId and p.product.gameAppId = :gameAppId")
    Set<String> findProductCodes(long buyerId, long gameAppId);
}
