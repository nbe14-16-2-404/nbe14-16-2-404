package com.back.domain.play.secret;

import com.back.global.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 비밀키를 AES-256-GCM으로 암호화한다. 저장 형식은 base64(IV 12바이트 + 암호문).
 * <p>
 * context(게임 id + 이름)를 함께 인증한다. DB에서 다른 게임의 암호문을 복사해 와도 풀리지 않는다.
 * 암호화 키가 없으면 서버는 뜨지만 비밀키 기능만 503-2으로 막는다. 평문으로 저장하는 길은 두지 않는다.
 */
@Component
public class SecretCipher {
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(@Value("${CUSTOM__PLAY__SECRET_ENCRYPTION_KEY:}") String base64Key) {
        if (base64Key.isBlank()) {
            this.key = null;
            return;
        }
        byte[] bytes = Base64.getDecoder().decode(base64Key.strip());
        if (bytes.length != 32)
            throw new IllegalStateException("CUSTOM__PLAY__SECRET_ENCRYPTION_KEY는 32바이트를 base64로 적은 값이어야 합니다.");
        this.key = new SecretKeySpec(bytes, "AES");
    }

    public String encrypt(String plain, String context) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] encrypted = run(Cipher.ENCRYPT_MODE, iv, plain.getBytes(StandardCharsets.UTF_8), context);
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV_BYTES + encrypted.length).put(iv).put(encrypted).array());
    }

    public String decrypt(String stored, String context) {
        byte[] iv = new byte[IV_BYTES];
        byte[] encrypted;
        try {
            ByteBuffer buffer = ByteBuffer.wrap(Base64.getDecoder().decode(stored));
            buffer.get(iv);
            encrypted = new byte[buffer.remaining()];
            buffer.get(encrypted);
        } catch (IllegalArgumentException | BufferUnderflowException e) {
            // 저장된 값의 형식이 깨진 경우. 원인 메시지도 붙이지 않는다.
            throw new IllegalStateException("비밀키를 처리하지 못했습니다.");
        }
        return new String(run(Cipher.DECRYPT_MODE, iv, encrypted, context), StandardCharsets.UTF_8);
    }

    private byte[] run(int mode, byte[] iv, byte[] input, String context) {
        if (key == null) throw new ServiceException("503-2", "비밀키 기능이 아직 설정되지 않았습니다.");
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            // 암호화 키를 바꿨거나 저장된 값이 손상된 경우. 값은 메시지에 넣지 않는다.
            throw new IllegalStateException("비밀키를 처리하지 못했습니다.", e);
        }
    }
}
