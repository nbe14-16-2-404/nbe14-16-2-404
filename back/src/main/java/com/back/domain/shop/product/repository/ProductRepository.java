package com.back.domain.shop.product.repository;

import com.back.domain.shop.product.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {
    boolean existsByGameAppId(long gameAppId);

    boolean existsByGameAppIdAndCode(long gameAppId, String code);

    List<Product> findByGameAppIdOrderById(long gameAppId);

    Optional<Product> findByGameAppIdAndCode(long gameAppId, String code);

    List<Product> findByGameAppId(long gameAppId);

    /**
     * 상점에 보여 줄 상품. 플랫폼 상품과, 지금 공개된 게임의 상품만 나온다. (공개되지 않은 게임의 상품은 살 수 없다)
     * 플랫폼 상품을 먼저, 그 안에서는 최근에 등록한 순으로 준다.
     */
    @Query(
            value = """
                    select p from Product p
                    where p.gameAppId = com.back.domain.shop.product.entity.Product.PLATFORM_GAME_APP_ID
                       or exists (
                            select 1 from GameApp g
                            where g.id = p.gameAppId
                              and g.status = com.back.domain.play.game.entity.GameAppStatus.PUBLISHED
                       )
                    order by case when p.gameAppId = com.back.domain.shop.product.entity.Product.PLATFORM_GAME_APP_ID
                                  then 0 else 1 end asc, p.id desc
                    """,
            countQuery = """
                    select count(p) from Product p
                    where p.gameAppId = com.back.domain.shop.product.entity.Product.PLATFORM_GAME_APP_ID
                       or exists (
                            select 1 from GameApp g
                            where g.id = p.gameAppId
                              and g.status = com.back.domain.play.game.entity.GameAppStatus.PUBLISHED
                       )
                    """
    )
    Page<Product> findShopProducts(Pageable pageable);
}
