package com.back.domain.wallet.ledger.entity;

import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 원장 한 줄. 지갑 잔액이 바뀐 기록 하나다.
 * <p>
 * 원장은 추가만 하고 고치거나 지우지 않는다. 잘못된 거래는 반대 금액의 줄을 하나 더 써서 바로잡는다. (기획서 v2 4-3)
 * 그래서 setter가 없고, @Immutable로 Hibernate도 이 엔티티의 변경을 UPDATE로 보내지 않는다.
 */
@Entity
@Immutable
@Table(indexes = @Index(name = "idx_ledger_entry_wallet", columnList = "wallet_id"))
@Getter
@NoArgsConstructor(access = PROTECTED)
public class LedgerEntry extends BaseEntity {
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "wallet_id")
    private Wallet wallet;

    // 늘었으면 양수, 줄었으면 음수
    @Column(nullable = false)
    private long amount;

    // 이 줄을 쓴 뒤의 잔액. 거래 내역 화면에서 줄마다 잔액을 보여 줄 수 있고, 어디서 어긋났는지 찾기도 쉽다.
    @Column(nullable = false)
    private long balanceAfter;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LedgerEntryType type;

    // 이 거래의 근거가 되는 행의 id. 무엇의 id인지는 type이 정한다 (LedgerEntryType 주석).
    // 여러 테이블을 가리키므로 FK는 걸지 않는다.
    private Long refId;

    // 사람이 읽을 사유. 운영자 지급처럼 근거 행이 없는 거래에서 왜 생겼는지 남긴다.
    @Column(length = 100)
    private String memo;

    /**
     * 원장 한 줄을 만든다. 지갑 잔액은 이미 바뀐 뒤여야 한다 (balanceAfter를 지갑에서 읽는다).
     * WalletService.post만 부른다.
     */
    public LedgerEntry(Wallet wallet, long amount, LedgerEntryType type, Long refId, String memo) {
        this.wallet = wallet;
        this.amount = amount;
        this.balanceAfter = wallet.getBalance();
        this.type = type;
        this.refId = refId;
        this.memo = memo;
    }
}
