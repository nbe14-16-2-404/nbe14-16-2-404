package com.back.domain.wallet.ledger.dto;

import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.ledger.entity.LedgerEntryType;

import java.time.LocalDateTime;

/**
 * 거래 내역 한 줄. 지갑 주인에게 보여 준다.
 * <p>
 * 원장의 refId는 넣지 않는다. 운영자 지급(GRANT)의 refId는 지급한 운영자의 회원 id라서 회원에게 보일 값이 아니다.
 *
 * @param amount       늘었으면 양수, 줄었으면 음수
 * @param balanceAfter 이 거래 뒤의 잔액
 * @param memo         사유. 없으면 null
 */
public record LedgerEntryDto(
        long id,
        LocalDateTime createdAt,
        LedgerEntryType type,
        long amount,
        long balanceAfter,
        String memo
) {
    public LedgerEntryDto(LedgerEntry entry) {
        this(
                entry.getId(),
                entry.getCreatedAt(),
                entry.getType(),
                entry.getAmount(),
                entry.getBalanceAfter(),
                entry.getMemo()
        );
    }
}
