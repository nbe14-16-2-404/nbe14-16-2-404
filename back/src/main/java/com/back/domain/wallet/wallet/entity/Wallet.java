package com.back.domain.wallet.wallet.entity;

import com.back.global.exception.ServiceException;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static lombok.AccessLevel.PROTECTED;

/**
 * 어의코인 지갑. 주인과 종류(WalletOwnerType)마다 하나다. 상품을 판 회원은 회원 지갑과 수익 지갑을 따로 가진다.
 * <p>
 * balance는 원장(LedgerEntry)의 합을 미리 계산해 둔 값이다. 잔액을 볼 때마다 원장 전체를 더하지 않으려고 둔다.
 * 그래서 balance는 원장 한 줄과 함께가 아니면 바꾸면 안 된다. 바꾸는 곳은 WalletService.post 하나뿐이다. (기획서 v2 4-3)
 * <p>
 * 회원 지갑과 플랫폼 지갑을 한 테이블에 두려고 회원 FK 대신 (ownerType, ownerId) 쌍으로 주인을 적는다.
 * 플랫폼 지갑에는 회원이 없어서 FK를 걸 수 없기 때문이다. 같은 주인의 지갑이 둘 생기지 않게 쌍에 유니크 제약을 건다.
 */
@Entity
@Table(
        uniqueConstraints = @UniqueConstraint(
                name = Wallet.UK_OWNER,
                columnNames = {"owner_type", "owner_id"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Wallet extends BaseEntity {
    // 유니크 제약 이름. 운영 DB에서 제약을 찾거나 로그를 읽을 때 알아보기 쉽게 이름을 정해 둔다.
    public static final String UK_OWNER = "uk_wallet_owner";

    // 플랫폼 지갑의 ownerId. 회원 id는 1부터라 겹치지 않는다.
    // null로 두지 않는 이유: 유니크 제약은 null끼리 같다고 보지 않아서, null이면 플랫폼 지갑이 여러 개 생길 수 있다.
    public static final long PLATFORM_OWNER_ID = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WalletOwnerType ownerType;

    @Column(nullable = false)
    private long ownerId;

    // 어의코인은 정수 단위라 long을 쓴다. 소수 오차가 생기는 double은 돈에 쓰지 않는다.
    @Column(nullable = false)
    private long balance;

    // 낙관적 락용 버전. 평소에는 비관적 락(WalletRepository.findWithLock...)으로 지갑 행을 잠그고 바꾼다.
    // 잠그지 않고 읽은 지갑을 실수로 바꿔도, 그사이 다른 요청이 바꿨다면 저장할 때 실패해서 잔액이 덮어써지지 않는다.
    @Version
    private long version;

    private Wallet(WalletOwnerType ownerType, long ownerId) {
        this.ownerType = ownerType;
        this.ownerId = ownerId;
    }

    /** 회원 지갑을 만든다. 잔액은 0에서 시작한다. */
    public static Wallet ofMember(long memberId) {
        return new Wallet(WalletOwnerType.MEMBER, memberId);
    }

    /** 제작자의 수익 지갑을 만든다. 잔액은 0에서 시작한다. */
    public static Wallet ofEarning(long memberId) {
        return new Wallet(WalletOwnerType.EARNING, memberId);
    }

    /** 플랫폼 지갑을 만든다. 잔액은 0에서 시작한다. */
    public static Wallet ofPlatform() {
        return new Wallet(WalletOwnerType.PLATFORM, PLATFORM_OWNER_ID);
    }

    /**
     * 잔액을 amount만큼 바꾼다. WalletService.post만 부른다. 원장 한 줄 없이 이 메서드만 부르면 잔액과 원장 합이 어긋난다.
     * <p>
     * 엔티티를 다른 패키지(service)에서 바꿔야 해서 public이지만, 다른 곳에서 부르지 않는다.
     *
     * @param amount 늘리면 양수, 줄이면 음수. 0은 기록할 것이 없으므로 받지 않는다.
     * @throws ServiceException 잔액이 음수가 되면 400-8
     */
    public void changeBalance(long amount) {
        if (amount == 0) throw new IllegalArgumentException("0원 거래는 기록하지 않습니다.");

        // Math.addExact: long 범위를 넘으면 조용히 음수로 바뀌지 않고 예외가 난다.
        long newBalance = Math.addExact(balance, amount);

        if (newBalance < 0) throw new ServiceException("400-8", "코인 잔액이 부족합니다.");

        this.balance = newBalance;
    }
}
