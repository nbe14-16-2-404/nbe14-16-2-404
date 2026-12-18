package com.back.domain.game.game.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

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

    @Test
    @DisplayName("게스트 대전 시작 - guestToken 쿠키 발급")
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
    }

    @Test
    @DisplayName("회원 대전 시작 - guestToken 쿠키 없음")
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
    }
}
