package com.back.domain.wallet.wallet.entity;

import com.back.domain.wallet.ledger.entity.LedgerEntry;
import com.back.domain.wallet.ledger.repository.LedgerEntryRepository;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 지갑·원장 엔티티의 규칙을 스프링 없이 확인한다.
 */
class WalletTest {
    @Test
    @DisplayName("잔액은 음수가 될 수 없다 (400-8). 실패하면 잔액은 그대로다")
    void t1() {
        Wallet wallet = Wallet.ofMember(1);
        wallet.changeBalance(30);

        assertThatThrownBy(() -> wallet.changeBalance(-31))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("400-8");
        assertThat(wallet.getBalance()).isEqualTo(30);

        wallet.changeBalance(-30);
        assertThat(wallet.getBalance()).isZero();
    }

    @Test
    @DisplayName("0코인 거래는 받지 않는다. long 범위를 넘으면 음수로 바뀌지 않고 예외가 난다")
    void t2() {
        Wallet wallet = Wallet.ofMember(1);

        assertThatThrownBy(() -> wallet.changeBalance(0)).isInstanceOf(IllegalArgumentException.class);

        wallet.changeBalance(Long.MAX_VALUE);
        assertThatThrownBy(() -> wallet.changeBalance(1)).isInstanceOf(ArithmeticException.class);
        assertThat(wallet.getBalance()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    @DisplayName("플랫폼 지갑은 ownerId가 0으로 고정이라 하나만 만들 수 있다")
    void t3() {
        Wallet platform = Wallet.ofPlatform();

        assertThat(platform.getOwnerType()).isEqualTo(WalletOwnerType.PLATFORM);
        assertThat(platform.getOwnerId()).isEqualTo(Wallet.PLATFORM_OWNER_ID);
    }

    @Test
    @DisplayName("원장은 고치거나 지울 수 없다: 저장소에 삭제 메서드가 없고, 엔티티에 setter가 없다")
    void t4() {
        assertThat(Arrays.stream(LedgerEntryRepository.class.getMethods()).map(Method::getName))
                .noneMatch(name -> name.startsWith("delete"));
        assertThat(Arrays.stream(LedgerEntry.class.getMethods()).map(Method::getName))
                .noneMatch(name -> name.startsWith("set"));
    }
}
