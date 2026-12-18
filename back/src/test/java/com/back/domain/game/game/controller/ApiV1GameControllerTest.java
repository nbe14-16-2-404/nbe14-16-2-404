package com.back.domain.game.game.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.game.repository.GameRepository;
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
}