package com.back.domain.shop.product.service;

import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * (game_app_id, code) 유니크 제약이 DB에 실제로 걸려 있는지 확인한다.
 * <p>
 * 플랫폼 상품은 잠글 게임 행이 없어서, 동시에 등록할 때 같은 코드를 막는 것은 이 제약뿐이다.
 * 서비스를 거치면 "같은 코드가 있는지" 확인에서 먼저 걸리므로, 저장소에 바로 저장해 제약만 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ProductUniqueConstraintTest {
    @Autowired
    ProductRepository productRepository;

    @Test
    @DisplayName("같은 코드의 플랫폼 상품을 두 번 저장하면 유니크 제약에 걸리고, 서비스는 그 예외를 중복 코드로 알아본다")
    void platformProduct() {
        productRepository.saveAndFlush(Product.ofPlatform("NAME_COLOR", "닉네임 색", 100));

        Throwable thrown = catchThrowable(
                () -> productRepository.saveAndFlush(Product.ofPlatform("NAME_COLOR", "다른 이름", 10)));

        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        // 실제 DB가 알려 주는 제약 이름으로도 서비스의 확인이 통하는지 본다. (가짜 예외로 본 것은 ProductServiceDuplicateCodeTest)
        assertThat(ProductService.isCodeUniqueViolation(thrown)).isTrue();
    }
}
