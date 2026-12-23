package com.back.domain.shop.purchase.repository;

import com.back.domain.shop.purchase.entity.Purchase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** 구매 저장소. */
public interface PurchaseRepository extends JpaRepository<Purchase, Long> {
    /** 같은 요청으로 이미 처리한 구매를 찾는다. */
    Optional<Purchase> findByBuyerIdAndIdempotencyKey(long buyerId, String idempotencyKey);

    /** 회원이 이미 가진 상품인지 확인한다. */
    boolean existsByBuyerIdAndProductId(long buyerId, long productId);
}
