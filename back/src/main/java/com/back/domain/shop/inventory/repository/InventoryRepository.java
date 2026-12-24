package com.back.domain.shop.inventory.repository;

import com.back.domain.shop.purchase.entity.Purchase;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 인벤토리 조회용 저장소. 구매(Purchase)를 읽기만 한다.
 * <p>
 * JpaRepository가 아니라 Repository를 상속해서 여기 적은 조회만 쓸 수 있게 한다.
 * 구매를 만들고 바꾸는 일은 PurchaseRepository와 PurchaseService가 맡는다.
 */
public interface InventoryRepository extends Repository<Purchase, Long> {
    /**
     * 회원이 산 것을 최근에 산 순으로. 상품을 함께 읽는다 (구매마다 상품을 따로 조회하지 않게).
     * id는 저장한 순서대로 커지므로 id 내림차순이 최근 순이다.
     */
    @Query("select p from Purchase p join fetch p.product where p.buyer.id = :buyerId order by p.id desc")
    List<Purchase> findByBuyerIdWithProduct(@Param("buyerId") long buyerId);
}
