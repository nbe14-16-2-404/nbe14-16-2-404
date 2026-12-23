package com.back.domain.play.secret;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// 테스트 전용 암호화 키 (0 32바이트). 실제 환경에서는 쓰지 않는다.
@SpringBootTest(properties = "CUSTOM__PLAY__SECRET_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@ActiveProfiles("test")
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class GameSecretDecryptTest {
    /** 서버가 지금 쓰는 키와 다른, 바꾸기 전의 키 */
    static final SecretCipher OLD_KEY = new SecretCipher("AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");

    @Autowired
    GameSecretService gameSecretService;
    @Autowired
    GameSecretRepository gameSecretRepository;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    MemberService memberService;

    Member owner;
    GameApp game;

    @BeforeEach
    void setUp() {
        owner = memberService.findByUsername("user1").get();
        game = gameAppService.create(owner, "게임", "", Place.template("3d"));
    }

    @Test
    @DisplayName("다른 키로 저장된 비밀키만 빼고 나머지는 돌려준다. 로그에는 게임 번호와 이름만 남는다")
    void skipsUndecryptable(CapturedOutput output) {
        String oldEncrypted = OLD_KEY.encrypt("old-value", game.getId() + ":OLD_KEY");
        gameSecretRepository.save(new GameSecret(game, "OLD_KEY", oldEncrypted));
        gameSecretRepository.save(new GameSecret(game, "BROKEN_KEY", "broken!"));
        gameSecretService.put(owner, game.getId(), "NEW_KEY", "new-value");

        int before = output.getAll().length();
        assertThat(gameSecretService.decryptAll(game.getId())).containsOnly(Map.entry("NEW_KEY", "new-value"));

        assertThat(output.getAll().substring(before).lines().filter(line -> line.contains("풀지 못해")))
                .hasSize(2)
                .anyMatch(line -> line.contains("게임 " + game.getId() + "의 비밀키 OLD_KEY"))
                .anyMatch(line -> line.contains("게임 " + game.getId() + "의 비밀키 BROKEN_KEY"))
                .noneMatch(line -> line.contains(oldEncrypted) || line.contains("broken!") || line.contains("-value"));
    }

    @Test
    @DisplayName("서버에 암호화 키가 없어도 예외 없이 빈 값을 돌려준다")
    void noServerKey() {
        gameSecretService.put(owner, game.getId(), "STDICT_KEY", "value");
        GameSecretService withoutKey = new GameSecretService(null, gameSecretRepository, new SecretCipher(""));

        assertThat(withoutKey.decryptAll(game.getId())).isEmpty();
    }

    @Test
    @DisplayName("DB 조회 실패는 숨기지 않는다")
    void databaseFailure() {
        GameSecretRepository broken = mock(GameSecretRepository.class);
        when(broken.findByGameAppIdOrderByName(1L)).thenThrow(new DataAccessResourceFailureException("DB 끊김"));

        assertThatThrownBy(() -> new GameSecretService(null, broken, OLD_KEY).decryptAll(1L))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
