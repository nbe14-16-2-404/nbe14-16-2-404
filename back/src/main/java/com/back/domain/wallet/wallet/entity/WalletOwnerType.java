package com.back.domain.wallet.wallet.entity;

/**
 * 지갑 주인의 종류.
 */
public enum WalletOwnerType {
    // 회원 지갑. ownerId는 회원 id다.
    MEMBER,
    // 플랫폼 지갑(수수료가 쌓이는 곳). 하나뿐이라 ownerId는 Wallet.PLATFORM_OWNER_ID로 고정한다.
    PLATFORM
}
