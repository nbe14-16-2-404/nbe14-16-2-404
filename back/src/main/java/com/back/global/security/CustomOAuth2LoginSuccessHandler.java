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
import java.util.regex.Pattern;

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

        if (!isAllowedRedirectUrl(redirectUrl)) {
            redirectUrl = "/";
        }
        rq.sendRedirect(redirectUrl);
    }

    // 플레이 화면 주소의 경로. 게임 번호는 숫자만 받는다. (예: /play/3)
    private static final Pattern PLAY_PATH = Pattern.compile("/play/\\d{1,19}");

    /**
     * 소셜 로그인 뒤 돌아가도 되는 주소인지.
     * <p>
     * 돌아갈 주소(state)는 로그인을 시작한 쪽이 정하므로 아무 주소나 받으면 로그인 직후 다른 사이트로 보낼 수 있다.
     * 그래서 우리 프론트의 정해진 화면만 허용한다: 메인, 내 정보, 플레이 화면(/play/{게임 번호}).
     * 플레이 화면은 공유받은 게임 링크로 들어온 사람이 로그인한 뒤 그 게임으로 돌아오게 하려고 허용한다.
     * 프론트(nextPath.ts의 toSocialNextPath)가 보내는 모양과 같아야 한다.
     */
    boolean isAllowedRedirectUrl(String redirectUrl) {
        if (redirectUrl.equals(frontendBaseUrl) || redirectUrl.equals(frontendBaseUrl + "/members/me")) return true;

        // 프론트 주소로 시작하는지와 그 뒤 경로 전체를 함께 본다. 경로를 통째로 맞춰 보므로
        // "http://localhost:3000.evil.com/play/3"이나 "/play/3/../.." 같은 값은 걸러진다.
        return redirectUrl.startsWith(frontendBaseUrl)
                && PLAY_PATH.matcher(redirectUrl.substring(frontendBaseUrl.length())).matches();
    }
}
