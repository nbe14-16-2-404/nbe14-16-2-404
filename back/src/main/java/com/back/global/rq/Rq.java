package com.back.global.rq;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.global.exception.ServiceException;
import com.back.global.security.SecurityUser;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class Rq {
    private final HttpServletRequest req;
    private final HttpServletResponse resp;
    private final MemberService memberService;

    // 비어 있으면 Domain 속성을 넣지 않아, 응답한 호스트에만 쿠키가 붙는다. (운영)
    @Value("${custom.site.cookieDomain:}")
    private String cookieDomain;

    public Member getActor() {
        return Optional.ofNullable(
                        SecurityContextHolder
                                .getContext()
                                .getAuthentication()
                )
                .map(Authentication::getPrincipal)
                .filter(principal -> principal instanceof SecurityUser)
                .map(principal -> (SecurityUser) principal)
                .map(securityUser -> new Member(securityUser.getId(), securityUser.getUsername(), securityUser.getNickname(), securityUser.getRole()))
                .orElse(null);
    }

    public Member getActorFromDb() {
        Member actor = getActor();

        if (actor == null) {
            return null;
        }

        return memberService.findById(actor.getId()).get();
    }

    public String getHeader(String name, String defaultValue) {
        return Optional
                .ofNullable(req.getHeader(name))
                .filter(headerValue -> !headerValue.isBlank())
                .orElse(defaultValue);
    }

    public void setHeader(String name, String value) {
        if (value == null) value = "";

        if (value.isBlank()) {
            resp.setHeader(name, "");
        } else {
            resp.setHeader(name, value);
        }
    }

    // 요청에 담긴 인증 정보. fromCookie는 쿠키에서 읽었는지(true) 헤더에서 읽었는지(false)를 뜻한다.
    public record AuthTokens(String apiKey, String accessToken, boolean fromCookie) {
    }

    // 인증 정보를 읽는 규칙은 여기 한 곳에만 둔다. (인증 필터와 로그아웃이 같이 쓴다)
    // Authorization 헤더(Bearer {apiKey} {accessToken})가 있으면 헤더를, 없으면 쿠키를 본다.
    public AuthTokens getAuthTokens() {
        String headerAuthorization = getHeader("Authorization", "");

        if (headerAuthorization.isBlank()) {
            return new AuthTokens(
                    getCookieValue("apiKey", ""),
                    getCookieValue("accessToken", ""),
                    true
            );
        }

        if (headerAuthorization.equals("Bearer")) headerAuthorization += " ";

        if (!headerAuthorization.startsWith("Bearer "))
            throw new ServiceException("401-2", "Authorization 헤더가 Bearer 형식이 아닙니다.");

        String[] headerAuthorizationBits = headerAuthorization.split(" ", 3);

        return new AuthTokens(
                headerAuthorizationBits[1],
                headerAuthorizationBits.length == 3 ? headerAuthorizationBits[2] : "",
                false
        );
    }

    public String getCookieValue(String name, String defaultValue) {
        return Arrays.stream(Optional.ofNullable(req.getCookies()).orElse(new Cookie[0]))
                .filter(cookie -> name.equals(cookie.getName()))
                .map(Cookie::getValue)
                .filter(value -> value != null && !value.isBlank())
                .findFirst()
                .orElse(defaultValue);
    }

    public void setCookie(String name, String value) {
        if (value == null) value = "";

        Cookie cookie = new Cookie(name, value);
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        if (!cookieDomain.isBlank()) cookie.setDomain(cookieDomain);
        cookie.setSecure(true);
        cookie.setAttribute("SameSite", "Strict");

        if (value.isBlank()) cookie.setMaxAge(0);
        else cookie.setMaxAge(60 * 60 * 24 * 365);

        resp.addCookie(cookie);
    }

    public void deleteCookie(String name) {
        setCookie(name, null);
    }

    @SneakyThrows
    public void sendRedirect(String url) {
        resp.sendRedirect(url);
    }
}