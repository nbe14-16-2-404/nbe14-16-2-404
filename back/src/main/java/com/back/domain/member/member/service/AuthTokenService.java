package com.back.domain.member.member.service;

import com.back.domain.member.member.entity.Member;
import com.back.standard.util.Ut;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class AuthTokenService {
    @Value("${custom.accessToken.expirationSeconds}")
    private int expireSeconds;

    @Value("${custom.jwt.secretKey}")
    private String secret;

    String genAccessToken(Member member) {
        long id = member.getId();
        String username = member.getUsername();
        String name = member.getName();
        String role = member.getRole().name();

        return Ut.jwt.toString(
                secret,
                expireSeconds,
                Map.of("id", id, "username", username, "name", name, "role", role)
        );
    }

    Map<String, Object> payload(String accessToken) {
        Map<String, Object> parsedPayload = Ut.jwt.payload(secret, accessToken);

        if (parsedPayload == null) return null;

        long id = ((Number) parsedPayload.get("id")).longValue();
        String username = (String) parsedPayload.get("username");
        String name = (String) parsedPayload.get("name");

        // role이 없는 토큰(role 추가 전에 발급된 토큰)은 유효하지 않은 것으로 보고 apiKey로 재발급받게 한다.
        if (!(parsedPayload.get("role") instanceof String role)) return null;

        return Map.of("id", id, "username", username, "name", name, "role", role);
    }
}
