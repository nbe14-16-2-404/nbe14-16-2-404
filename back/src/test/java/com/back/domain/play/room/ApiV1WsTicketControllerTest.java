package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import org.junit.jupiter.api.BeforeEach;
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
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiV1WsTicketControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    MemberService memberService;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    PlayTicketService playTicketService;
    @Autowired
    ObjectMapper mapper;

    Member owner;
    long publishedId;
    long draftOnlyId;

    @BeforeEach
    void setUp() {
        owner = memberService.findByUsername("user1").get();
        publishedId = gameAppService.create(owner, "입장권 테스트", "", Place.template("3d")).getId();
        gameAppService.publish(owner, publishedId);
        draftOnlyId = gameAppService.create(owner, "초안만", "", Place.template("3d")).getId();
    }

    ResultActions issue(String body) throws Exception {
        return mvc.perform(post("/api/v1/ws-tickets").contentType(MediaType.APPLICATION_JSON).content(body)).andDo(print());
    }

    String ticketOf(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).path("data").path("ticket").asString();
    }

    @Test
    @DisplayName("발행된 게임의 입장권을 받으면, 그 입장권에 로그인한 회원과 게임이 담긴다")
    @WithUserDetails("user2")
    void t1() throws Exception {
        ResultActions result = issue("{\"gameAppId\": %d}".formatted(publishedId))
                .andExpect(handler().handlerType(ApiV1WsTicketController.class))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(30));

        PlayTicket ticket = playTicketService.consume(ticketOf(result));
        Member user2 = memberService.findByUsername("user2").get();
        assertThat(ticket.memberId()).isEqualTo(user2.getId());
        assertThat(ticket.nickname()).isEqualTo(user2.getName());
        assertThat(ticket.gameAppId()).isEqualTo(publishedId);
        assertThat(ticket.draft()).isFalse();
    }

    @Test
    @DisplayName("게임 주인은 발행 전 게임의 테스트 플레이 입장권을 받을 수 있다")
    @WithUserDetails("user1")
    void t2() throws Exception {
        ResultActions result = issue("{\"gameAppId\": %d, \"draft\": true}".formatted(draftOnlyId))
                .andExpect(status().isCreated());

        assertThat(playTicketService.consume(ticketOf(result)).draft()).isTrue();
    }

    @Test
    @DisplayName("게임 주인이 아니면 테스트 플레이 입장권을 받을 수 없다 (403-3)")
    @WithUserDetails("user2")
    void t3() throws Exception {
        issue("{\"gameAppId\": %d, \"draft\": true}".formatted(publishedId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-3"));
    }

    @Test
    @DisplayName("발행 전이거나 없는 게임의 입장권은 받을 수 없다 (404-1)")
    @WithUserDetails("user1")
    void t4() throws Exception {
        issue("{\"gameAppId\": %d}".formatted(draftOnlyId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
        issue("{\"gameAppId\": 999999}")
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("테스트 플레이 입장권인데 게임이 없으면 400-1")
    @WithUserDetails("user1")
    void t5() throws Exception {
        issue("{\"draft\": true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("게임 없이 받은 입장권에는 게임이 담기지 않는다 (게임 방에는 들어갈 수 없다)")
    @WithUserDetails("user1")
    void t7() throws Exception {
        ResultActions result = issue("{}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"));

        PlayTicket ticket = playTicketService.consume(ticketOf(result));
        assertThat(ticket.gameAppId()).isNull();
        assertThat(ticket.draft()).isFalse();
    }

    @Test
    @DisplayName("로그인하지 않으면 입장권을 받을 수 없다 (401-1)")
    void t6() throws Exception {
        issue("{\"gameAppId\": %d}".formatted(publishedId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }
}
