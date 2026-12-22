package com.back.domain.play.secret;

import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretCipherTest {
    final SecretCipher cipher = new SecretCipher("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");

    @Test
    @DisplayName("같은 값도 매번 다른 암호문이 되고, 다시 풀면 원래 값이다")
    void roundTrip() {
        String a = cipher.encrypt("값", "1:KEY");
        assertThat(a).isNotEqualTo(cipher.encrypt("값", "1:KEY"));
        assertThat(cipher.decrypt(a, "1:KEY")).isEqualTo("값");
    }

    @Test
    @DisplayName("다른 게임으로 옮긴 암호문은 풀리지 않는다")
    void boundToGame() {
        String stored = cipher.encrypt("값", "1:KEY");
        assertThatThrownBy(() -> cipher.decrypt(stored, "2:KEY")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("형식이 깨진 값도 다른 복호화 실패와 같은 예외로 알린다")
    void malformed() {
        for (String broken : new String[]{"base64 아님!", "AAAA", ""}) {
            assertThatThrownBy(() -> cipher.decrypt(broken, "1:KEY")).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    @DisplayName("암호화 키가 없으면 평문으로 저장하지 않고 503-2")
    void noKey() {
        assertThatThrownBy(() -> new SecretCipher("").encrypt("값", "1:KEY"))
                .isInstanceOf(ServiceException.class).hasMessageContaining("503-2");
    }
}
