package com.back.domain.wallet.wallet.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.wallet.ledger.dto.LedgerEntryDto;
import com.back.domain.wallet.wallet.dto.WalletDto;
import com.back.domain.wallet.wallet.entity.WalletOwnerType;
import com.back.domain.wallet.wallet.service.WalletService;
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
 * 내 어의코인 잔액과 거래 내역. 읽기만 한다. 로그인한 회원 자신의 지갑만 보여 주므로 회원 id를 받지 않는다.
 * <p>
 * 지갑은 첫 거래 때 만들어진다. 아직 지갑이 없는 회원은 잔액 0, 거래 내역 없음으로 응답하고, 여기서 지갑을 만들지 않는다.
 */
@RestController
@RequestMapping("/api/v1/wallet")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1WalletController", description = "API 어의코인 지갑 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1WalletController {
    private final WalletService walletService;
    private final Rq rq;

    @GetMapping
    @Operation(summary = "내 잔액", description = "아직 거래가 없으면 잔액 0")
    public RsData<WalletDto> getWallet() {
        Member actor = rq.getActor();

        WalletDto wallet = walletService.findByMember(actor)
                .map(WalletDto::new)
                .orElseGet(() -> new WalletDto(WalletOwnerType.MEMBER, actor.getId(), 0));

        return new RsData<>("200-1", "잔액입니다.", wallet);
    }

    @GetMapping("/ledger")
    @Operation(
            summary = "내 거래 내역",
            description = "최신 순. type으로 지급(GRANT)·충전(CHARGE)·구매(PURCHASE)·판매 수익(SALE)·정산(PAYOUT)을 구분한다. "
                    + "amount는 늘었으면 양수, 줄었으면 음수. createdAt에는 시간대가 붙는다"
    )
    public RsData<PageDto<LedgerEntryDto>> getLedger(
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>(
                "200-1",
                "거래 내역입니다.",
                new PageDto<>(walletService.findEntryPage(rq.getActor(), page, pageSize).map(LedgerEntryDto::new))
        );
    }
}
