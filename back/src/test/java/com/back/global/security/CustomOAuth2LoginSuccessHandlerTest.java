package com.back.global.security;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class CustomOAuth2LoginSuccessHandlerTest {
    @Autowired
    private CustomOAuth2LoginSuccessHandler customOAuth2LoginSuccessHandler;
    @Autowired
    private MemberService memberService;
    @Value("${FRONTEND_BASE_URL:http://localhost:3000}")
    private String frontendBaseUrl;

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("소셜 로그인에 성공하면 apiKey를 새로 발급해 저장하고, 새 apiKey와 accessToken을 쿠키로 내려준다.")
    @WithUserDetails("KAKAO__sample1")
    void t1() throws Exception {
        String oldApiKey = memberService.findByUsername("KAKAO__sample1").get().getApiKey();

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        // Rq가 현재 요청·응답을 찾을 수 있게 한다.
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));

        customOAuth2LoginSuccessHandler.onAuthenticationSuccess(
                request,
                response,
                SecurityContextHolder.getContext().getAuthentication()
        );

        Member member = memberService.findByUsername("KAKAO__sample1").get();

        assertThat(member.getApiKey()).isNotEqualTo(oldApiKey);
        assertThat(memberService.findByApiKey(oldApiKey)).isEmpty();

        Cookie apiKeyCookie = response.getCookie("apiKey");
        assertThat(apiKeyCookie.getValue()).isEqualTo(member.getApiKey());
        assertThat(apiKeyCookie.isHttpOnly()).isTrue();

        Cookie accessTokenCookie = response.getCookie("accessToken");
        assertThat(accessTokenCookie.getValue()).isNotBlank();
        assertThat(accessTokenCookie.isHttpOnly()).isTrue();

        assertThat(response.getRedirectedUrl()).isEqualTo("/");
    }

    // 로그인을 시작할 때 넘긴 "돌아갈 주소"로 소셜 로그인을 끝내고, 실제로 보내는 주소를 돌려준다.
    private String redirectedUrlFor(String redirectUrl) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        // CustomOAuth2AuthorizationRequestResolver가 만드는 state와 같은 모양: Base64("돌아갈 주소#임의 값")
        request.setParameter("state", Base64.getUrlEncoder()
                .encodeToString((redirectUrl + "#nonce").getBytes(StandardCharsets.UTF_8)));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));

        customOAuth2LoginSuccessHandler.onAuthenticationSuccess(
                request,
                response,
                SecurityContextHolder.getContext().getAuthentication()
        );

        return response.getRedirectedUrl();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("돌아갈 주소가 프론트의 메인·내 정보·플레이 화면이면 그 주소로 보낸다")
    @ValueSource(strings = {"", "/members/me", "/play/3", "/play/1234567890"})
    @WithUserDetails("KAKAO__sample1")
    void allowedRedirect(String path) throws Exception {
        assertThat(redirectedUrlFor(frontendBaseUrl + path)).isEqualTo(frontendBaseUrl + path);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("돌아갈 주소가 허용한 화면이 아니면 메인(/)으로 보낸다")
    @ValueSource(strings = {
            // 다른 사이트
            "https://evil.example/play/3",
            "//evil.example/play/3",
            // 프론트 주소로 시작하는 것처럼 보이는 다른 사이트
            "{front}.evil.example/play/3",
            "{front}@evil.example/play/3",
            // 플레이 화면이 아닌 경로, 게임 번호가 숫자가 아닌 경로
            "{front}/wallet",
            "{front}/play/",
            "{front}/play/abc",
            "{front}/play/3/../../members/me",
            "{front}/play/3?draft=1",
            "{front}/play/3/",
            // 프론트 주소 없이 경로만
            "/play/3"
    })
    @WithUserDetails("KAKAO__sample1")
    void rejectedRedirect(String redirectUrl) throws Exception {
        assertThat(redirectedUrlFor(redirectUrl.replace("{front}", frontendBaseUrl))).isEqualTo("/");
    }
}
