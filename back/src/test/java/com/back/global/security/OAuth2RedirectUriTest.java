package com.back.global.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 소셜 로그인 시작 시 제공자에게 넘기는 redirect_uri를 확인한다.
 * 이 값이 콘솔에 등록한 주소와 다르면 운영 소셜 로그인이 통째로 끊긴다.
 */
public class OAuth2RedirectUriTest {
    private static String redirectUriOf(MockMvc mvc, String provider) throws Exception {
        String location = mvc
                .perform(get("/oauth2/authorization/" + provider))
                .andExpect(status().isFound())
                .andReturn()
                .getResponse()
                .getHeader("Location");

        String encoded = UriComponentsBuilder.fromUriString(location)
                .build()
                .getQueryParams()
                .getFirst("redirect_uri");

        return URLDecoder.decode(encoded, StandardCharsets.UTF_8);
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    class 환경변수_없음 {
        @Autowired
        private MockMvc mvc;

        @Test
        @DisplayName("OAUTH2_REDIRECT_BASE_URL이 없으면 요청한 서버 주소로 콜백을 받는다 (로컬)")
        void t1() throws Exception {
            assertThat(redirectUriOf(mvc, "kakao")).isEqualTo("http://localhost/login/oauth2/code/kakao");
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("test")
    @TestPropertySource(properties = "OAUTH2_REDIRECT_BASE_URL=https://front.example")
    class 환경변수_있음 {
        @Autowired
        private MockMvc mvc;

        @Test
        @DisplayName("OAUTH2_REDIRECT_BASE_URL이 있으면 그 주소(프론트)로 콜백을 받는다 (운영). 카카오·구글·네이버 모두")
        void t1() throws Exception {
            assertThat(redirectUriOf(mvc, "kakao")).isEqualTo("https://front.example/login/oauth2/code/kakao");
            assertThat(redirectUriOf(mvc, "google")).isEqualTo("https://front.example/login/oauth2/code/google");
            assertThat(redirectUriOf(mvc, "naver")).isEqualTo("https://front.example/login/oauth2/code/naver");
        }
    }
}
