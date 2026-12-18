package com.back.domain.game.game.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.game.game.service.GameService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1GameControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameRepository gameRepository;
    @Autowired
    private GameService gameService;
    @Autowired
    private MemberService memberService;

    @Test
    @DisplayName("게스트 대전 시작 - guestToken 쿠키 발급, DB 저장 확인")
    void t1() throws Exception {
        ResultActions resultActions = mvc
                .perform(post("/api/v1/games"))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("start"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.msg").value("대전이 시작되었습니다."))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.guest").value(true))
                .andExpect(cookie().exists("guestToken"));

        // DB 저장 확인: 응답의 id로 게임을 찾고, 쿠키의 guestToken과 같은지 확인
        MvcResult mvcResult = resultActions.andReturn();
        long gameId = ((Number) JsonPath.read(mvcResult.getResponse().getContentAsString(), "$.data.id")).longValue();
        Cookie guestTokenCookie = mvcResult.getResponse().getCookie("guestToken");

        Game game = gameRepository.findById(gameId).get();

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.getMember()).isNull();
        assertThat(game.getGuestToken()).isEqualTo(guestTokenCookie.getValue());
    }

    @Test
    @DisplayName("회원 대전 시작 - guestToken 쿠키 없음, DB 저장 확인")
    @WithUserDetails("user1")
    void t2() throws Exception {
        ResultActions resultActions = mvc
                .perform(post("/api/v1/games"))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("start"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.guest").value(false))
                .andExpect(cookie().doesNotExist("guestToken"));

        // DB 저장 확인: 응답의 id로 게임을 찾고, 회원이 user1인지 확인
        MvcResult mvcResult = resultActions.andReturn();
        long gameId = ((Number) JsonPath.read(mvcResult.getResponse().getContentAsString(), "$.data.id")).longValue();

        Game game = gameRepository.findById(gameId).get();

        assertThat(game.getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.getGuestToken()).isNull();
        assertThat(game.getMember().getUsername()).isEqualTo("user1");
    }

    @Test
    @DisplayName("대전 조회 - 회원 본인 대전")
    @WithUserDetails("user1")
    void t3() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("getItem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(game.getId()))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.guest").value(false));
    }

    @Test
    @DisplayName("대전 조회 - 게스트 본인 대전 (guestToken 쿠키 일치)")
    void t4() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/games/" + game.getId())
                                .cookie(new Cookie("guestToken", "guest-token-owner"))
                )
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("getItem"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(game.getId()))
                .andExpect(jsonPath("$.guest").value(true));
    }

    @Test
    @DisplayName("대전 조회 - 다른 회원의 대전이면 403-2")
    @WithUserDetails("user1")
    void t5() throws Exception {
        Member user2 = memberService.findByUsername("user2").get();
        Game game = gameService.startForMember(user2);

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("getItem"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"))
                .andExpect(jsonPath("$.msg").value("본인의 대전이 아닙니다."));
    }

    @Test
    @DisplayName("대전 조회 - 게스트 대전인데 guestToken이 다르면 403-2")
    void t6() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(
                        get("/api/v1/games/" + game.getId())
                                .cookie(new Cookie("guestToken", "guest-token-other"))
                )
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("대전 조회 - 게스트 대전인데 guestToken 쿠키가 없으면 403-2")
    void t7() throws Exception {
        Game game = gameService.startForGuest("guest-token-owner");

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("대전 조회 - 회원 대전을 비로그인으로 조회하면 403-2")
    void t8() throws Exception {
        Member user1 = memberService.findByUsername("user1").get();
        Game game = gameService.startForMember(user1);

        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/" + game.getId()))
                .andDo(print());

        resultActions
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));
    }

    @Test
    @DisplayName("대전 조회 - 없는 대전이면 404-1")
    @WithUserDetails("user1")
    void t9() throws Exception {
        ResultActions resultActions = mvc
                .perform(get("/api/v1/games/999999"))
                .andDo(print());

        resultActions
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"))
                .andExpect(jsonPath("$.msg").value("존재하지 않는 대전입니다."));
    }
}
