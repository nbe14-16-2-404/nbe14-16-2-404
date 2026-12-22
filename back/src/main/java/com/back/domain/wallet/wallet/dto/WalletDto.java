package com.back.domain.wallet.wallet.dto;

import com.back.domain.wallet.wallet.entity.Wallet;
import com.back.domain.wallet.wallet.entity.WalletOwnerType;

/**
 * 지갑 응답. 잔액 화면과 운영자 지급 응답에 쓴다.
 */
public record WalletDto(
        WalletOwnerType ownerType,
        long ownerId,
        long balance
) {
    public WalletDto(Wallet wallet) {
        this(wallet.getOwnerType(), wallet.getOwnerId(), wallet.getBalance());
    }
}
