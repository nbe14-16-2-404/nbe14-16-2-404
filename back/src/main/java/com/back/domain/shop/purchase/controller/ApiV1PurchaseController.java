package com.back.domain.shop.purchase.controller;

import com.back.domain.shop.purchase.dto.PurchaseDto;
import com.back.domain.shop.purchase.entity.Purchase;
import com.back.domain.shop.purchase.service.PurchaseService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 상품 구매 API. 로그인한 회원 자신의 코인으로만 사므로 구매자 id를 받지 않는다. */
@RestController
@RequestMapping("/api/v1/purchases")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1PurchaseController", description = "API 상품 구매 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1PurchaseController {
    private final PurchaseService purchaseService;
    private final Rq rq;

    /**
     * 구매 요청. 가격은 받지 않는다. 받으면 사용자가 값을 바꿔 보낼 수 있으므로 서버의 상품 가격을 쓴다.
     *
     * @param productId 살 상품의 id. 빠졌을 때 0으로 바뀌지 않고 400-1이 되게 Long으로 받는다.
     */
    public record PurchaseReqBody(@NotNull Long productId) {
    }

    @PostMapping
    @Operation(
            summary = "상품 구매",
            description = "Idempotency-Key 헤더에 구매 시도마다 새로 만든 값(UUID)을 보낸다. 재전송할 때는 같은 값을 보내면 한 번만 처리한다. "
                    + "잔액이 부족하면 400-8, 없는 상품이거나 공개되지 않은 게임의 상품이면 404-1, "
                    + "자기 게임의 상품이면 403-6, 다른 상품에 쓴 키면 409-9, 이미 가진 상품이면 409-10"
    )
    public RsData<PurchaseDto> purchase(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = Purchase.MAX_KEY_LENGTH) String idempotencyKey,
            @Valid @RequestBody PurchaseReqBody reqBody
    ) {
        Purchase purchase = purchaseService.purchase(rq.getActor(), reqBody.productId(), idempotencyKey);

        return new RsData<>("201-1", "상품을 구매했습니다.", new PurchaseDto(purchase));
    }
}
