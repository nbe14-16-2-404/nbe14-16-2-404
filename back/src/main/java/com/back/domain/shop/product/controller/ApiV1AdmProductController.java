package com.back.domain.shop.product.controller;

import com.back.domain.shop.product.dto.ProductRegisterReqBody;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 운영자용 상품 API. /api/v1/adm/** 은 SecurityConfig에서 운영자(ADMIN)만 들어올 수 있다 (아니면 403-1).
 */
@RestController
@RequestMapping("/api/v1/adm/products")
@RequiredArgsConstructor
@Tag(name = "ApiV1AdmProductController", description = "관리자용 API 플랫폼 상품 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1AdmProductController {
    private final ProductService productService;

    @PostMapping
    @Operation(
            summary = "플랫폼 상품 등록",
            description = "어느 게임에도 속하지 않는 플랫폼 상품을 등록한다. 응답 data는 상품 ID. "
                    + "같은 코드의 플랫폼 상품이 있으면 409-6, 코드·이름·가격이 잘못되면 400-1"
    )
    public RsData<Long> register(@Valid @RequestBody ProductRegisterReqBody reqBody) {
        Product product = productService.registerPlatformProduct(
                reqBody.code(), reqBody.name().strip(), reqBody.priceAsLong());

        return new RsData<>("201-1", "플랫폼 상품을 등록했습니다.", product.getId());
    }
}
