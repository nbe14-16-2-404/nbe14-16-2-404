package com.back.domain.wallet.wallet.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.wallet.wallet.dto.WalletDto;
import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.domain.wallet.wallet.service.WalletService;
import com.back.global.exception.ServiceException;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * 운영자용 어의코인 API. /api/v1/adm/** 은 SecurityConfig에서 운영자(ADMIN)만 들어올 수 있다 (아니면 403-1).
 */
@RestController
@RequestMapping("/api/v1/adm/members/{memberId}")
@RequiredArgsConstructor
@Tag(name = "ApiV1AdmWalletController", description = "관리자용 API 어의코인 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1AdmWalletController {
    // 한 번에 지급할 수 있는 최대 코인. 운영자 실수(0을 더 누름)로 큰 금액이 나가는 것을 막는다.
    static final long MAX_GRANT_AMOUNT = 100_000;

    private final WalletService walletService;
    private final MemberService memberService;
    private final Rq rq;

    /**
     * 코인 지급 요청.
     *
     * @param amount 지급할 코인 (1 ~ MAX_GRANT_AMOUNT, 정수만)
     * @param memo   지급 사유. 원장에 남는다.
     */
    public record CoinGrantReqBody(
            // long이 아니라 BigDecimal로 받는 이유: Jackson은 기본으로 소수를 정수 필드에 잘라 넣는다.
            // long이면 {"amount": 1.9}가 오류 없이 1코인 지급이 된다. 돈은 조용히 바뀌면 안 되므로 받은 그대로 검사한다.
            // @Digits(fraction = 0): 소수점 아래 자릿수(scale)를 보므로 1.9는 물론 1.0도 400-1이다.
            // 값이 정수여도 "1.0"처럼 소수점을 붙여 보내면 거절한다. 금액은 정수로만 보내야 한다는 규칙을 단순하게 지킨다.
            @NotNull @Min(1) @Max(MAX_GRANT_AMOUNT) @Digits(integer = 6, fraction = 0) BigDecimal amount,
            @NotBlank @Size(max = 100) String memo
    ) {
    }

    // @Transactional을 컨트롤러에 붙이지 않는다. WalletService.grant가 지갑 만들기와 지급을 각각 다른 트랜잭션으로 연다.
    // 컨트롤러에서 트랜잭션을 열면 그 안에서 지갑을 만들게 되어 DB 연결을 두 개씩 쓰게 된다 (WalletService.ensureWallet 주석).
    @PostMapping("/coin-grants")
    @Operation(summary = "코인 지급", description = "원장에 지급(GRANT) 한 줄을 남긴다. 없는 회원이면 404-1, 금액·사유가 잘못되면 400-1")
    public RsData<WalletDto> grant(
            @PathVariable long memberId,
            @Valid @RequestBody CoinGrantReqBody reqBody
    ) {
        Member member = memberService.findById(memberId)
                .orElseThrow(() -> new ServiceException("404-1", "존재하지 않는 회원입니다."));

        // 위에서 정수·범위를 검사했으므로 longValueExact가 실패하지 않는다.
        long amount = reqBody.amount().longValueExact();
        Wallet wallet = walletService.grant(rq.getActor(), member, amount, reqBody.memo().strip());

        return new RsData<>(
                "201-1",
                "%s님에게 %,d코인을 지급했습니다.".formatted(member.getNickname(), amount),
                new WalletDto(wallet)
        );
    }
}
