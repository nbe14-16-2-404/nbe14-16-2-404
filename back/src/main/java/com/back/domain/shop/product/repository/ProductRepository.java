package com.back.domain.shop.product.repository;

import com.back.domain.shop.product.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {
    boolean existsByGameAppId(long gameAppId);

    boolean existsByGameAppIdAndCode(long gameAppId, String code);

    List<Product> findByGameAppIdOrderById(long gameAppId);

    Optional<Product> findByGameAppIdAndCode(long gameAppId, String code);

    List<Product> findByGameAppId(long gameAppId);
}
