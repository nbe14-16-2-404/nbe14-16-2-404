package com.back.global.security;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.global.rq.Rq;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Component
@RequiredArgsConstructor
public class CustomOAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {
    private final MemberService memberService;
    private final Rq rq;

    @Value("${FRONTEND_BASE_URL:http://localhost:3000}")
    private String frontendBaseUrl;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException, ServletException {
        Member actor = rq.getActorFromDb();

        // 일반 로그인과 같은 방식으로 apiKey를 새로 발급한다.
        String apiKey = memberService.reissueApiKey(actor);
        String accessToken = memberService.genAccessToken(actor);

        rq.setCookie("apiKey", apiKey);
        rq.setCookie("accessToken", accessToken);

        // 기본 리다이렉트 URL
        String redirectUrl = "/";

        // state 파라미터 확인
        String stateParam = request.getParameter("state");

        if (stateParam != null) {
            // Base64 URL-safe 디코딩, '#' 앞은 redirectUrl, 뒤는 originState
            String decodedStateParam = new String(Base64.getUrlDecoder().decode(stateParam), StandardCharsets.UTF_8);
            redirectUrl = decodedStateParam.split("#", 2)[0];
        }

        // 실습에서 사용하는 프론트엔드의 두 목적지만 허용합니다.
        if (!redirectUrl.equals(frontendBaseUrl) && !redirectUrl.equals(frontendBaseUrl + "/members/me")) {
            redirectUrl = "/";
        }
        rq.sendRedirect(redirectUrl);
    }
}
