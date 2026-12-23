package com.back.domain.wallet.ledger.repository;

import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.wallet.entity.Wallet;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 원장 저장소.
 * <p>
 * JpaRepository가 아니라 Repository를 상속해서, 여기 적은 메서드만 쓸 수 있게 한다.
 * JpaRepository를 쓰면 delete·deleteAll 같은 삭제 메서드가 저절로 생기는데, 원장은 지우면 안 되기 때문이다.
 */
public interface LedgerEntryRepository extends Repository<LedgerEntry, Long> {
    LedgerEntry save(LedgerEntry entry);

    /** 지갑의 원장을 최신 순으로 */
    List<LedgerEntry> findByWalletOrderByIdDesc(Wallet wallet);

    /** 지갑의 원장을 한 쪽씩. 순서는 pageable에 적는다 (거래 내역 화면). */
    Page<LedgerEntry> findByWallet(Wallet wallet, Pageable pageable);

    /** 지갑의 원장 금액 합. 원장이 없으면 0. 지갑 잔액(balance)과 항상 같아야 한다. */
    @Query("select coalesce(sum(e.amount), 0) from LedgerEntry e where e.wallet = :wallet")
    long sumAmountByWallet(@Param("wallet") Wallet wallet);
}
