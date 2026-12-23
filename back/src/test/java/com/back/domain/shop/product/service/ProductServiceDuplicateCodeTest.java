package com.back.domain.shop.product.service;

import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import com.back.global.exception.ServiceException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 두 요청이 "같은 코드가 있는지" 확인을 동시에 통과한 뒤 저장할 때의 처리.
 * <p>
 * 실제로 동시에 요청하지 않고, 저장소를 가짜로 바꿔 "확인은 통과했는데 저장에서 막힌" 상황을 만든다.
 * 유니크 제약이 실제로 걸려 있는지는 ProductUniqueConstraintTest가 따로 확인한다.
 */
class ProductServiceDuplicateCodeTest {
    final ProductRepository productRepository = mock(ProductRepository.class);
    final ProductService productService = new ProductService(productRepository, mock(GameAppRepository.class));

    /** 같은 코드가 없다고 확인된 뒤, 저장할 때 e가 나는 상황 */
    void saveFailsWith(DataIntegrityViolationException e) {
        when(productRepository.existsByGameAppIdAndCode(anyLong(), anyString())).thenReturn(false);
        when(productRepository.saveAndFlush(any(Product.class))).thenThrow(e);
    }

    static DataIntegrityViolationException violationOf(String constraintName) {
        return new DataIntegrityViolationException(
                "could not execute statement",
                new ConstraintViolationException("could not execute statement", new SQLException(), constraintName));
    }

    @Test
    @DisplayName("저장할 때 코드 유니크 제약에 걸리면 409-6으로 알린다 (H2와 PostgreSQL의 제약 이름 표기 모두)")
    void uniqueViolation() {
        for (String constraintName : new String[]{
                "uk_product_game_app_code",
                "PUBLIC.UK_PRODUCT_GAME_APP_CODE_INDEX_1 ON PUBLIC.PRODUCT(GAME_APP_ID NULLS FIRST, CODE NULLS FIRST)"
        }) {
            saveFailsWith(violationOf(constraintName));

            assertThatThrownBy(() -> productService.registerPlatformProduct("NAME_COLOR", "닉네임 색", 100))
                    .isInstanceOf(ServiceException.class)
                    .hasMessageContaining("409-6");
        }
    }

    @Test
    @DisplayName("다른 무결성 오류는 중복 코드로 바꾸지 않고 그대로 올린다")
    void otherViolation() {
        DataIntegrityViolationException otherConstraint = violationOf("some_other_constraint");
        DataIntegrityViolationException noConstraintName = violationOf(null);
        DataIntegrityViolationException noCause = new DataIntegrityViolationException("invalid byte sequence");

        for (DataIntegrityViolationException e : new DataIntegrityViolationException[]{otherConstraint, noConstraintName, noCause}) {
            saveFailsWith(e);

            assertThatThrownBy(() -> productService.registerPlatformProduct("NAME_COLOR", "닉네임 색", 100))
                    .isSameAs(e);
        }
    }

    @Test
    @DisplayName("같은 코드가 이미 있으면 저장을 시도하지 않고 409-6으로 알린다")
    void existsCheck() {
        when(productRepository.existsByGameAppIdAndCode(Product.PLATFORM_GAME_APP_ID, "NAME_COLOR")).thenReturn(true);

        assertThatThrownBy(() -> productService.registerPlatformProduct("NAME_COLOR", "닉네임 색", 100))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("409-6");

        assertThat(org.mockito.Mockito.mockingDetails(productRepository).getInvocations())
                .noneMatch(invocation -> invocation.getMethod().getName().equals("saveAndFlush"));
    }
}
