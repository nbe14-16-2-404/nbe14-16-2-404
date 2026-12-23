package com.back.domain.play.secret;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 비밀키는 쓰기만 할 수 있다. 주인에게도 이름만 보여 주고, 값은 외부 호출 직전에 서버 안에서만 쓴다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class GameSecretService {
    private final GameAppRepository gameAppRepository;
    private final GameSecretRepository gameSecretRepository;
    private final SecretCipher secretCipher;

    @Transactional(readOnly = true)
    public List<GameSecretDto> findAll(Member actor, long gameAppId) {
        gameAppRepository.findById(gameAppId).get().checkOwner(actor);
        return dtos(gameAppId);
    }

    @Transactional
    public List<GameSecretDto> put(Member actor, long gameAppId, String name, String value) {
        // 같은 이름을 동시에 처음 등록해도 유니크 제약에 걸리지 않게 게임 행을 잠근다.
        GameApp gameApp = gameAppRepository.findWithLockById(gameAppId).get();
        gameApp.checkOwner(actor);

        String encrypted = secretCipher.encrypt(value, context(gameAppId, name));
        gameSecretRepository.findByGameAppIdAndName(gameAppId, name).ifPresentOrElse(
                secret -> secret.modifyEncryptedValue(encrypted),
                () -> gameSecretRepository.save(new GameSecret(gameApp, name, encrypted))
        );
        return dtos(gameAppId);
    }

    @Transactional
    public List<GameSecretDto> delete(Member actor, long gameAppId, String name) {
        gameAppRepository.findWithLockById(gameAppId).get().checkOwner(actor);
        gameSecretRepository.delete(gameSecretRepository.findByGameAppIdAndName(gameAppId, name).get());
        return dtos(gameAppId);
    }

    /**
     * 방 서버가 HttpGateway.Grant를 만들 때 쓴다. API 응답이나 스크립트에는 절대 넘기지 않는다.
     * <p>
     * 풀지 못한 비밀키(암호화 키가 바뀌었거나 없음)는 등록되지 않은 것처럼 뺀다. 비밀키 하나 때문에 게임에 못 들어가는 일이 없게.
     */
    @Transactional(readOnly = true)
    public Map<String, String> decryptAll(long gameAppId) {
        Map<String, String> secrets = new HashMap<>();
        for (GameSecret secret : gameSecretRepository.findByGameAppIdOrderByName(gameAppId)) {
            String name = secret.getName();
            tryDecrypt(gameAppId, secret).ifPresentOrElse(
                    value -> secrets.put(name, value),
                    // 값과 암호문은 로그에 남기지 않는다
                    () -> log.warn("게임 {}의 비밀키 {}를 풀지 못해 빼고 진행합니다. 암호화 키를 확인하거나 비밀키를 다시 등록해야 합니다.", gameAppId, name)
            );
        }
        return secrets;
    }

    private List<GameSecretDto> dtos(long gameAppId) {
        return gameSecretRepository.findByGameAppIdOrderByName(gameAppId).stream()
                .map(secret -> new GameSecretDto(secret.getName(), tryDecrypt(gameAppId, secret).isPresent()))
                .toList();
    }

    private Optional<String> tryDecrypt(long gameAppId, GameSecret secret) {
        try {
            return Optional.of(secretCipher.decrypt(secret.getEncryptedValue(), context(gameAppId, secret.getName())));
        } catch (IllegalStateException | ServiceException e) {
            return Optional.empty();
        }
    }

    private static String context(long gameAppId, String name) {
        return gameAppId + ":" + name;
    }
}
