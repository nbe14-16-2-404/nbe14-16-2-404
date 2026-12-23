package com.back.domain.wallet.ledger.dto;

import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.ledger.entity.LedgerEntryType;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 거래 내역 한 줄. 지갑 주인에게 보여 준다.
 * <p>
 * 원장의 refId와 memo는 넣지 않는다.
 * - refId: 운영자 지급(GRANT)의 refId는 지급한 운영자의 회원 id라서 회원에게 보일 값이 아니다.
 * - memo: 운영자가 지급할 때 적는 사유인데, 회원에게 보인다는 안내 없이 적어 온 값이다 (내부 메모가 섞여 있을 수 있다).
 *   회원에게 보여 줄 문구가 필요해지면 운영자 화면에 그 사실을 알리고 따로 넣는다.
 *
 * @param createdAt    거래 시각. 시간대(오프셋)를 붙여 내보낸다. 원장에는 시간대 없는 서버 시각(LocalDateTime)으로 남아 있어서
 *                     그대로 내보내면 브라우저가 자기 시간대의 시각으로 읽는다. 서버가 UTC면 한국에서 9시간 이르게 보인다.
 * @param amount       늘었으면 양수, 줄었으면 음수
 * @param balanceAfter 이 거래 뒤의 잔액
 */
public record LedgerEntryDto(
        long id,
        OffsetDateTime createdAt,
        LedgerEntryType type,
        long amount,
        long balanceAfter
) {
    public LedgerEntryDto(LedgerEntry entry) {
        this(
                entry.getId(),
                // 원장의 시각은 서버 시간대로 적혔으므로 같은 시간대로 읽는다. (서버 시간대를 바꾸면 그 전 기록은 어긋난다)
                entry.getCreatedAt().atZone(ZoneId.systemDefault()).toOffsetDateTime(),
                entry.getType(),
                entry.getAmount(),
                entry.getBalanceAfter()
        );
    }
}
