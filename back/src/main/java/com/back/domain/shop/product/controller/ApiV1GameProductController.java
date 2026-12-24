package com.back.domain.shop.product.controller;

import com.back.domain.shop.product.dto.ProductDto;
import com.back.domain.shop.product.dto.ProductRegisterReqBody;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/game-apps/{gameAppId}/products")
@RequiredArgsConstructor
@Tag(name = "ApiV1GameProductController", description = "API 게임 상품 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameProductController {
    private final ProductService productService;
    private final Rq rq;

    @GetMapping
    @Operation(
            summary = "내 게임의 상품 목록 (에디터)",
            description = "먼저 등록한 순서. 없는 게임이면 404-1, 주인이 아니면 403-3"
    )
    public RsData<List<ProductDto>> getGameProducts(@PathVariable long gameAppId) {
        List<ProductDto> products = productService.findMyGameProducts(rq.getActor(), gameAppId).stream()
                .map(ProductDto::new)
                .toList();

        return new RsData<>("200-1", "게임 상품 목록입니다.", products);
    }

    @PostMapping
    @Operation(
            summary = "게임 상품 등록",
            description = "자기 게임에 상품을 등록한다. 응답 data는 상품 ID. "
                    + "없는 게임이면 404-1, 주인이 아니면 403-3, 그 게임에 같은 코드가 있으면 409-6, 코드·이름·가격이 잘못되면 400-1"
    )
    public RsData<Long> register(
            @PathVariable long gameAppId,
            @Valid @RequestBody ProductRegisterReqBody reqBody
    ) {
        Product product = productService.registerGameProduct(
                rq.getActor(), gameAppId, reqBody.code(), reqBody.name().strip(), reqBody.priceAsLong());

        return new RsData<>("201-1", "상품을 등록했습니다.", product.getId());
    }
}
