package com.back.domain.wallet.wallet.repository;

import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.domain.wallet.wallet.entity.WalletOwnerType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

/**
 * 지갑 저장소.
 */
public interface WalletRepository extends JpaRepository<Wallet, Long> {
    /** 잔액을 보기만 할 때 쓴다. 이렇게 읽은 지갑으로 잔액을 바꾸지 않는다. */
    Optional<Wallet> findByOwnerTypeAndOwnerId(WalletOwnerType ownerType, long ownerId);

    // 잔액을 바꿀 때 쓴다. 지갑 행을 잠가서, 같은 지갑을 바꾸는 다른 요청은 이 트랜잭션이 끝날 때까지 기다린다.
    // 잠그지 않으면 두 요청이 같은 잔액(예: 100)을 읽고 각자 +50을 해서 둘 다 150을 저장할 수 있다 (갱신 손실).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Wallet> findWithLockByOwnerTypeAndOwnerId(WalletOwnerType ownerType, long ownerId);
}
