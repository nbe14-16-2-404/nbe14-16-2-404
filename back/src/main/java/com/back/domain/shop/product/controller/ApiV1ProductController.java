package com.back.domain.shop.product.controller;

import com.back.domain.shop.product.dto.ShopProductDto;
import com.back.domain.shop.product.service.ShopService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 상점 목록 API. 읽기만 한다. 구매는 POST /api/v1/purchases 로 한다.
 */
@RestController
@RequestMapping("/api/v1/products")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1ProductController", description = "API 상점 상품 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1ProductController {
    private final ShopService shopService;
    private final Rq rq;

    @GetMapping
    @Operation(
            summary = "상점 상품 목록",
            description = "플랫폼 상품과 공개된 게임의 상품. 플랫폼 상품이 먼저, 그 안에서는 최근에 등록한 순. "
                    + "owned는 내가 이미 산 상품, mine은 내 게임의 상품(살 수 없음)"
    )
    public RsData<PageDto<ShopProductDto>> getProducts(
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>(
                "200-1",
                "상품 목록입니다.",
                new PageDto<>(shopService.findPage(rq.getActor(), page, pageSize))
        );
    }
}
