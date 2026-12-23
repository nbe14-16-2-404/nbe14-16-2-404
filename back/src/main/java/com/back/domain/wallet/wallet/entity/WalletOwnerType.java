package com.back.domain.wallet.wallet.entity;

/**
 * 지갑 주인의 종류.
 */
public enum WalletOwnerType {
    // 회원 지갑. ownerId는 회원 id다.
    MEMBER,
    // 제작자 수익 지갑. ownerId는 제작자의 회원 id다. 정산받기 전의 판매 수익이라, 상품을 사는 데는 쓸 수 없다.
    EARNING,
    // 플랫폼 지갑(수수료가 쌓이는 곳). 하나뿐이라 ownerId는 Wallet.PLATFORM_OWNER_ID로 고정한다.
    PLATFORM
}
