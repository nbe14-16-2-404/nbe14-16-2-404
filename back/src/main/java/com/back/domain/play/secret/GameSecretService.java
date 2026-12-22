package com.back.domain.play.secret;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 비밀키는 쓰기만 할 수 있다. 주인에게도 이름만 보여 주고, 값은 외부 호출 직전에 서버 안에서만 쓴다. */
@Service
@RequiredArgsConstructor
public class GameSecretService {
    private final GameAppRepository gameAppRepository;
    private final GameSecretRepository gameSecretRepository;
    private final SecretCipher secretCipher;

    @Transactional(readOnly = true)
    public List<String> findNames(Member actor, long gameAppId) {
        gameAppRepository.findById(gameAppId).get().checkOwner(actor);
        return names(gameAppId);
    }

    @Transactional
    public List<String> put(Member actor, long gameAppId, String name, String value) {
        // 같은 이름을 동시에 처음 등록해도 유니크 제약에 걸리지 않게 게임 행을 잠근다.
        GameApp gameApp = gameAppRepository.findWithLockById(gameAppId).get();
        gameApp.checkOwner(actor);

        String encrypted = secretCipher.encrypt(value, context(gameAppId, name));
        gameSecretRepository.findByGameAppIdAndName(gameAppId, name).ifPresentOrElse(
                secret -> secret.modifyEncryptedValue(encrypted),
                () -> gameSecretRepository.save(new GameSecret(gameApp, name, encrypted))
        );
        return names(gameAppId);
    }

    @Transactional
    public List<String> delete(Member actor, long gameAppId, String name) {
        gameAppRepository.findWithLockById(gameAppId).get().checkOwner(actor);
        gameSecretRepository.delete(gameSecretRepository.findByGameAppIdAndName(gameAppId, name).get());
        return names(gameAppId);
    }

    /** 방 서버가 HttpGateway.Grant를 만들 때 쓴다. API 응답이나 스크립트에는 절대 넘기지 않는다. */
    @Transactional(readOnly = true)
    public Map<String, String> decryptAll(long gameAppId) {
        return gameSecretRepository.findByGameAppIdOrderByName(gameAppId).stream()
                .collect(Collectors.toMap(
                        GameSecret::getName,
                        secret -> secretCipher.decrypt(secret.getEncryptedValue(), context(gameAppId, secret.getName()))
                ));
    }

    private List<String> names(long gameAppId) {
        return gameSecretRepository.findByGameAppIdOrderByName(gameAppId).stream().map(GameSecret::getName).toList();
    }

    private static String context(long gameAppId, String name) {
        return gameAppId + ":" + name;
    }
}
