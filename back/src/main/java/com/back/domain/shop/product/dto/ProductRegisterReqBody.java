package com.back.domain.shop.product.dto;

import com.back.domain.shop.product.entity.Product;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 상품 등록 요청. 게임 상품과 플랫폼 상품이 같은 모양이다.
 *
 * @param code  게임 스크립트가 상품을 부르는 이름. 대문자로 시작하고 대문자·숫자·_ 만 (예: CHECKPOINT)
 * @param name  상점과 구매 확인 창에 보이는 이름
 * @param price 가격 (1 ~ 1,000,000코인, 정수만)
 */
public record ProductRegisterReqBody(
        // message를 직접 쓰면 GlobalExceptionHandler가 메시지 형식을 해석하지 못해 500이 난다. 기본 메시지를 쓴다.
        @NotBlank @Pattern(regexp = Product.CODE_PATTERN) String code,
        @NotBlank @Size(max = Product.MAX_NAME_LENGTH) String name,
        // long이 아니라 BigDecimal로 받는 이유: Jackson은 기본으로 소수를 정수 필드에 잘라 넣는다.
        // long이면 {"price": 1.9}가 오류 없이 1코인 상품이 된다. 돈은 조용히 바뀌면 안 되므로 받은 그대로 검사한다.
        // (운영자 코인 지급의 CoinGrantReqBody와 같은 방식)
        @NotNull @Min(Product.MIN_PRICE) @Max(Product.MAX_PRICE) @Digits(integer = 7, fraction = 0) BigDecimal price
) {
    /** 위에서 정수·범위를 검사했으므로 longValueExact가 실패하지 않는다. */
    public long priceAsLong() {
        return price.longValueExact();
    }
}
