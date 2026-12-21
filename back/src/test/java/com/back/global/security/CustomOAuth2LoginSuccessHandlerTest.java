package com.back.global.security;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class CustomOAuth2LoginSuccessHandlerTest {
    @Autowired
    private CustomOAuth2LoginSuccessHandler customOAuth2LoginSuccessHandler;
    @Autowired
    private MemberService memberService;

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
}
