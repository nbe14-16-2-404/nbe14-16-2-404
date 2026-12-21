package com.back.domain.member.member.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import jakarta.servlet.http.Cookie;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1MemberControllerTest {
    @Autowired
    private MemberService memberService;
    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("회원가입")
    void t1() throws Exception {
        ResultActions resultActions = mvc
                .perform(
                        post("/api/v1/members")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "usernew",
                                            "password": "1234",
                                            "nickname": "무명"
                                        }
                                        """.stripIndent())
                )
                .andDo(print());

        Member member = memberService.findByUsername("usernew").get();

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("join"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.msg").value("%s님 환영합니다. 회원가입이 완료되었습니다.".formatted(member.getName())))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.id").value(member.getId()))
                .andExpect(jsonPath("$.data.createdAt").value(Matchers.startsWith(member.getCreatedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.data.modifiedAt").value(Matchers.startsWith(member.getModifiedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.data.name").value(member.getName()))
                .andExpect(jsonPath("$.data.isAdmin").value(member.isAdmin()));
    }

    @Test
    @DisplayName("회원가입, 소셜 회원 아이디 형식이면 400-1")
    void t16() throws Exception {
        ResultActions resultActions = mvc
                .perform(
                        post("/api/v1/members")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "KAKAO__1",
                                            "password": "1234",
                                            "nickname": "무명"
                                        }
                                        """.stripIndent())
                )
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("join"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value("사용할 수 없는 아이디입니다."));

        assertThat(memberService.findByUsername("KAKAO__1")).isEmpty();
    }

    @Test
    @DisplayName("회원가입, 비밀번호가 UTF-8 기준 72바이트를 넘으면 400-1")
    void t18() throws Exception {
        // 한글은 한 글자가 3바이트라 25자(75바이트)면 글자 수 제한(30자) 안이어도 암호화할 수 없다.
        mvc
                .perform(
                        post("/api/v1/members")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "usernew",
                                            "password": "%s",
                                            "nickname": "무명"
                                        }
                                        """.formatted("가".repeat(25)))
                )
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value("비밀번호는 72바이트 이하여야 합니다. (한글은 한 글자가 3바이트)"));

        assertThat(memberService.findByUsername("usernew")).isEmpty();
    }

    @Test
    @DisplayName("회원가입, 한글 24자(72바이트) 비밀번호와 앞뒤 공백이 있는 비밀번호는 그대로 가입되고 로그인된다")
    void t19() throws Exception {
        for (String password : new String[]{"가".repeat(24), " ab "}) {
            String username = "user" + password.length();

            mvc
                    .perform(
                            post("/api/v1/members")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"username": "%s", "password": "%s", "nickname": "무명"}
                                            """.formatted(username, password))
                    )
                    .andExpect(status().isCreated());

            mvc
                    .perform(
                            post("/api/v1/members/login")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("""
                                            {"username": "%s", "password": "%s"}
                                            """.formatted(username, password))
                    )
                    .andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("로그인, 비밀번호가 72바이트를 넘으면 500이 아니라 401-1")
    void t20() throws Exception {
        mvc
                .perform(
                        post("/api/v1/members/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"username": "user1", "password": "%s"}
                                        """.formatted("가".repeat(25)))
                )
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"))
                .andExpect(jsonPath("$.msg").value("비밀번호가 일치하지 않습니다."));
    }

    @Test
    @DisplayName("로그인")
    void t2() throws Exception {
        String oldApiKey = memberService.findByUsername("user1").get().getApiKey();

        ResultActions resultActions = mvc
                .perform(
                        post("/api/v1/members/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "user1",
                                            "password": "1234"
                                        }
                                        """.stripIndent())
                )
                .andDo(print());

        Member member = memberService.findByUsername("user1").get();

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("login"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("%s님 환영합니다.".formatted(member.getName())))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.item").exists())
                .andExpect(jsonPath("$.data.item.id").value(member.getId()))
                .andExpect(jsonPath("$.data.item.createdAt").value(Matchers.startsWith(member.getCreatedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.data.item.modifiedAt").value(Matchers.startsWith(member.getModifiedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.data.item.name").value(member.getName()))
                .andExpect(jsonPath("$.data.item.isAdmin").value(member.isAdmin()))
                .andExpect(jsonPath("$.data.apiKey").doesNotExist())
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andExpect(
                        result -> {
                            Cookie apiKeyCookie = result.getResponse().getCookie("apiKey");
                            assertThat(apiKeyCookie.getValue()).isEqualTo(member.getApiKey());
                            assertThat(apiKeyCookie.getValue()).isNotEqualTo(oldApiKey);
                            assertThat(apiKeyCookie.getPath()).isEqualTo("/");
                            assertThat(apiKeyCookie.isHttpOnly()).isTrue();

                            Cookie accessTokenCookie = result.getResponse().getCookie("accessToken");
                            assertThat(accessTokenCookie.getValue()).isNotBlank();
                            assertThat(accessTokenCookie.getPath()).isEqualTo("/");
                            assertThat(accessTokenCookie.isHttpOnly()).isTrue();
                        }
                );
    }


    @Test
    @DisplayName("내 정보")
    @WithUserDetails("user1")
    void t3() throws Exception {
        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/members/me")
                )
                .andDo(print());

        Member member = memberService.findByUsername("user1").get();

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(member.getId()))
                .andExpect(jsonPath("$.createdAt").value(Matchers.startsWith(member.getCreatedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.modifiedAt").value(Matchers.startsWith(member.getModifiedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.name").value(member.getName()))
                .andExpect(jsonPath("$.username").value(member.getUsername()))
                .andExpect(jsonPath("$.isAdmin").value(member.isAdmin()));
    }

    @Test
    @DisplayName("내 정보, with apiKey Cookie")
    void t4() throws Exception {
        Member actor = memberService.findByUsername("user1").get();
        String actorApiKey = actor.getApiKey();

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/members/me")
                                .cookie(new Cookie("apiKey", actorApiKey))
                )
                .andDo(print());

        Member member = memberService.findByUsername("user1").get();

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(member.getId()))
                .andExpect(jsonPath("$.createdAt").value(Matchers.startsWith(member.getCreatedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.modifiedAt").value(Matchers.startsWith(member.getModifiedAt().toString().substring(0, 20))))
                .andExpect(jsonPath("$.username").value(member.getUsername()))
                .andExpect(jsonPath("$.name").value(member.getName()));
    }


    @Test
    @DisplayName("로그아웃")
    void t6() throws Exception {
        ResultActions resultActions = mvc
                .perform(
                        delete("/api/v1/members/logout")
                )
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("logout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("로그아웃 되었습니다."))
                .andExpect(result -> {
                    Cookie apiKeyCookie = result.getResponse().getCookie("apiKey");
                    assertThat(apiKeyCookie.getValue()).isEmpty();
                    assertThat(apiKeyCookie.getMaxAge()).isEqualTo(0);
                    assertThat(apiKeyCookie.getPath()).isEqualTo("/");
                    assertThat(apiKeyCookie.isHttpOnly()).isTrue();

                    Cookie accessTokenCookie = result.getResponse().getCookie("accessToken");
                    assertThat(accessTokenCookie.getValue()).isEmpty();
                    assertThat(accessTokenCookie.getMaxAge()).isEqualTo(0);
                    assertThat(accessTokenCookie.getPath()).isEqualTo("/");
                    assertThat(accessTokenCookie.isHttpOnly()).isTrue();
                });
    }

    @Test
    @DisplayName("로그아웃하면 DB의 apiKey가 삭제되어, 그 apiKey로는 더 이상 인증할 수 없다")
    void t11() throws Exception {
        String apiKey = memberService.findByUsername("user1").get().getApiKey();

        mvc
                .perform(
                        delete("/api/v1/members/logout")
                                .cookie(new Cookie("apiKey", apiKey))
                )
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"));

        assertThat(memberService.findByUsername("user1").get().getApiKey()).isNull();

        mvc
                .perform(
                        get("/api/v1/members/me")
                                .cookie(new Cookie("apiKey", apiKey))
                )
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-3"));
    }

    @Test
    @DisplayName("로그아웃, Authorization 헤더의 apiKey도 삭제된다")
    void t12() throws Exception {
        String apiKey = memberService.findByUsername("user1").get().getApiKey();

        mvc
                .perform(
                        delete("/api/v1/members/logout")
                                .header("Authorization", "Bearer " + apiKey)
                )
                .andDo(print())
                .andExpect(status().isOk());

        assertThat(memberService.findByUsername("user1").get().getApiKey()).isNull();
    }

    @Test
    @DisplayName("로그아웃, 무효인 apiKey여도 성공하고 다른 회원의 apiKey는 그대로다")
    void t13() throws Exception {
        String user1ApiKey = memberService.findByUsername("user1").get().getApiKey();

        mvc
                .perform(
                        delete("/api/v1/members/logout")
                                .cookie(new Cookie("apiKey", "wrong-api-key"))
                )
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"));

        assertThat(memberService.findByUsername("user1").get().getApiKey()).isEqualTo(user1ApiKey);
    }

    @Test
    @DisplayName("로그아웃도 인증과 같은 규칙으로 Authorization 헤더를 읽는다")
    void t15() throws Exception {
        String apiKey = memberService.findByUsername("user1").get().getApiKey();

        // 헤더가 Bearer 형식이 아니면 인증과 똑같이 401-2
        mvc
                .perform(
                        delete("/api/v1/members/logout")
                                .header("Authorization", "key")
                )
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-2"));

        // 헤더가 있으면 쿠키는 보지 않는다. (apiKey가 비어 있는 헤더 + 쿠키 → 삭제하지 않음)
        mvc
                .perform(
                        delete("/api/v1/members/logout")
                                .header("Authorization", "Bearer")
                                .cookie(new Cookie("apiKey", apiKey))
                )
                .andDo(print())
                .andExpect(status().isOk());

        assertThat(memberService.findByUsername("user1").get().getApiKey()).isEqualTo(apiKey);
    }

    @Test
    @DisplayName("로그아웃한 뒤 다시 로그인하면 새 apiKey가 발급된다")
    void t14() throws Exception {
        String oldApiKey = memberService.findByUsername("user1").get().getApiKey();

        mvc
                .perform(
                        delete("/api/v1/members/logout")
                                .cookie(new Cookie("apiKey", oldApiKey))
                )
                .andExpect(status().isOk());

        mvc
                .perform(
                        post("/api/v1/members/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "user1",
                                            "password": "1234"
                                        }
                                        """.stripIndent())
                )
                .andExpect(status().isOk());

        String newApiKey = memberService.findByUsername("user1").get().getApiKey();

        assertThat(newApiKey).isNotBlank().isNotEqualTo(oldApiKey);
    }

    @Test
    @DisplayName("엑세스 토큰이 만료되었거나 유효하지 않다면 apiKey를 통해서 재발급")
    void t7() throws Exception {
        Member actor = memberService.findByUsername("user1").get();
        String actorApiKey = actor.getApiKey();

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/members/me")
                                .header("Authorization", "Bearer " + actorApiKey + " wrong-access-token")
                )
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberController.class))
                .andExpect(handler().methodName("me"))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", not(blankOrNullString())))
                .andExpect(
                        result -> {
                            Cookie accessTokenCookie = result.getResponse().getCookie("accessToken");
                            assertThat(accessTokenCookie.getValue()).isNotBlank();
                            assertThat(accessTokenCookie.getPath()).isEqualTo("/");
                            assertThat(accessTokenCookie.isHttpOnly()).isTrue();

                            String headerAuthorization = result.getResponse().getHeader("Authorization");
                            assertThat(headerAuthorization).isNotBlank();

                            assertThat(headerAuthorization).isEqualTo(accessTokenCookie.getValue());
                        }
                );
    }

    @Test
    @DisplayName("다시 로그인하면 이전 apiKey 쿠키로는 인증할 수 없고, 무효가 된 쿠키는 지워진다")
    void t9() throws Exception {
        String oldApiKey = memberService.findByUsername("user1").get().getApiKey();

        mvc
                .perform(
                        post("/api/v1/members/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "user1",
                                            "password": "1234"
                                        }
                                        """.stripIndent())
                )
                .andExpect(status().isOk());

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/members/me")
                                .cookie(new Cookie("apiKey", oldApiKey))
                )
                .andDo(print());

        resultActions
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-3"))
                .andExpect(jsonPath("$.msg").value("API 키가 유효하지 않습니다."))
                .andExpect(result -> {
                    Cookie apiKeyCookie = result.getResponse().getCookie("apiKey");
                    assertThat(apiKeyCookie.getValue()).isEmpty();
                    assertThat(apiKeyCookie.getMaxAge()).isEqualTo(0);

                    Cookie accessTokenCookie = result.getResponse().getCookie("accessToken");
                    assertThat(accessTokenCookie.getValue()).isEmpty();
                    assertThat(accessTokenCookie.getMaxAge()).isEqualTo(0);
                });
    }

    @Test
    @DisplayName("Authorization 헤더로 보낸 apiKey가 무효일 때는 401-3만 응답하고 쿠키는 건드리지 않는다")
    void t10() throws Exception {
        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/members/me")
                                .header("Authorization", "Bearer wrong-api-key")
                )
                .andDo(print());

        resultActions
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-3"))
                .andExpect(result -> {
                    assertThat(result.getResponse().getCookie("apiKey")).isNull();
                    assertThat(result.getResponse().getCookie("accessToken")).isNull();
                });
    }

    @Test
    @DisplayName("Authorization 헤더가 Bearer 형식이 아닐 때 오류")
    void t8() throws Exception {
        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/members/me")
                                .header("Authorization", "key")
                )
                .andDo(print());

        resultActions
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-2"))
                .andExpect(jsonPath("$.msg").value("Authorization 헤더가 Bearer 형식이 아닙니다."));
    }

    @Test
    @DisplayName("회원가입, 무효가 된 apiKey 쿠키가 남아 있어도 가입된다")
    void t17() throws Exception {
        // 다른 기기 로그인이나 로그아웃으로 무효가 된 쿠키가 남은 브라우저에서 가입하는 상황
        mvc
                .perform(
                        post("/api/v1/members")
                                .cookie(new Cookie("apiKey", "no-such-api-key"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "username": "usernew",
                                            "password": "1234",
                                            "nickname": "무명"
                                        }
                                        """.stripIndent())
                )
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"));
    }
}
