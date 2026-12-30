package com.back.domain.wallet.payment.controller;

import com.back.domain.wallet.payment.dto.PaymentDto;
import com.back.domain.wallet.payment.entity.ChargePackage;
import com.back.domain.wallet.payment.entity.Payment;
import com.back.domain.wallet.payment.service.PaymentService;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 코인 충전 API. 주문 생성 → (브라우저에서 토스 결제창) → 승인 순서로 부른다. */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "ApiV1PaymentController", description = "API 코인 충전 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1PaymentController {
    private final PaymentService paymentService;
    private final Rq rq;

    /**
     * 충전 주문 요청. 금액 대신 충전 상품을 받는다. 금액과 코인은 서버가 정한다.
     *
     * @param chargePackage 충전 상품
     */
    public record PaymentCreateReqBody(@NotNull ChargePackage chargePackage) {
    }

    @PostMapping
    @Operation(
            summary = "충전 주문 생성",
            description = "응답의 orderId와 amountKrw로 토스 결제창을 띄운다. 없는 충전 상품이면 400-1, 서버에 토스 키가 없으면 503-3"
    )
    public RsData<PaymentDto> create(@Valid @RequestBody PaymentCreateReqBody reqBody) {
        Payment payment = paymentService.createOrder(rq.getActor(), reqBody.chargePackage());

        return new RsData<>("201-1", "충전 주문을 만들었습니다.", new PaymentDto(payment));
    }

    /**
     * 승인 요청. 토스가 성공 페이지 주소에 붙여 준 값을 그대로 보낸다.
     *
     * @param amount 주문 금액과 다르면 거절한다. 빠졌을 때 0으로 바뀌지 않고 400-1이 되게 Long으로 받는다.
     */
    public record PaymentConfirmReqBody(
            @NotBlank @Size(max = 200) String paymentKey,
            @NotBlank @Size(max = 64) String orderId,
            @NotNull Long amount
    ) {
    }

    @PostMapping("/confirm")
    @Operation(
            summary = "결제 승인",
            description = "결제창에서 돌아온 뒤 10분 안에 부른다. 승인되면 코인이 들어온다. 같은 요청을 다시 보내도 한 번만 충전된다. "
                    + "금액이 주문과 다르면 400-10, 토스가 거절하면 400-11, 남의 주문이면 403-2, 없는 주문이면 404-1, "
                    + "이미 실패한 주문이면 409-12, 서버에 토스 키가 없으면 503-3, "
                    + "승인 결과를 확인하지 못하면 503-4 (같은 값으로 다시 요청하면 된다)"
    )
    public RsData<PaymentDto> confirm(@Valid @RequestBody PaymentConfirmReqBody reqBody) {
        Payment payment = paymentService.confirm(
                rq.getActor(), reqBody.orderId(), reqBody.paymentKey(), reqBody.amount());

        return new RsData<>("200-1", "코인을 충전했습니다.", new PaymentDto(payment));
    }
}
