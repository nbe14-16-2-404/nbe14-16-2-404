package com.back.domain.play.room;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.service.FriendshipService;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.Collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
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
    @Autowired
    FriendshipService friendshipService;
    /**
     * 같이 하기의 방 확인은 실제 방이 있어야 해서 PlaySocketJoinTest 에서 본다.
     * 여기서는 그 결과에 따라 응답 코드가 맞게 나가는지만 본다
     */
    @MockitoBean
    RoomManager roomManager;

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

    @Test
    @DisplayName("같이 하기: 친구가 있는 방이면, 그 방으로 들어가는 입장권을 준다")
    @WithUserDetails("user2")
    void t8() throws Exception {
        Member user2 = memberService.findByUsername("user2").get();
        Friendship friendship = friendshipService.request(owner, user2.getId());
        friendshipService.accept(friendship);
        when(roomManager.checkFriendRoom(eq(publishedId), eq(publishedId + ":v1:7"), any(), anyInt()))
                .thenReturn(RoomManager.FriendRoomCheck.OK);

        ResultActions result = issue("{\"gameAppId\": %d, \"roomId\": \"%d:v1:7\"}".formatted(publishedId, publishedId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"));

        assertThat(playTicketService.consume(ticketOf(result)).roomId()).isEqualTo(publishedId + ":v1:7");
        // 방에 친구가 있는지 볼 때 내 친구 목록을 넘긴다
        verify(roomManager).checkFriendRoom(eq(publishedId), eq(publishedId + ":v1:7"),
                argThat((Collection<Long> ids) -> ids.contains(owner.getId())), anyInt());
    }

    @Test
    @DisplayName("같이 하기: 그 방에 지금 내 친구가 없으면 403-5")
    @WithUserDetails("user2")
    void t9() throws Exception {
        when(roomManager.checkFriendRoom(anyLong(), any(), any(), anyInt()))
                .thenReturn(RoomManager.FriendRoomCheck.NO_FRIEND);

        issue("{\"gameAppId\": %d, \"roomId\": \"%d:v1:7\"}".formatted(publishedId, publishedId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-5"));
    }

    @Test
    @DisplayName("같이 하기: 그 방이 꽉 찼으면 409-7")
    @WithUserDetails("user2")
    void t10() throws Exception {
        when(roomManager.checkFriendRoom(anyLong(), any(), any(), anyInt()))
                .thenReturn(RoomManager.FriendRoomCheck.FULL);

        issue("{\"gameAppId\": %d, \"roomId\": \"%d:v1:7\"}".formatted(publishedId, publishedId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-7"));
    }

    @Test
    @DisplayName("같이 하기: roomId 는 테스트 플레이나 게임 없는 입장권과 함께 쓸 수 없다 (400-1)")
    @WithUserDetails("user1")
    void t11() throws Exception {
        issue("{\"gameAppId\": %d, \"draft\": true, \"roomId\": \"x\"}".formatted(draftOnlyId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        issue("{\"roomId\": \"x\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        verify(roomManager, never()).checkFriendRoom(anyLong(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("비공개 방: 맞는 방 코드면, 그 비공개 방으로 들어가는 입장권을 준다")
    @WithUserDetails("user2")
    void t12() throws Exception {
        when(roomManager.checkPrivateRoom(eq(publishedId), eq("AB23CD"), anyInt()))
                .thenReturn(new RoomManager.PrivateRoomCheck(RoomManager.PrivateRoomCheck.Result.OK, publishedId + ":v1:p7"));

        ResultActions result = issue("{\"gameAppId\": %d, \"roomCode\": \"AB23CD\"}".formatted(publishedId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"));

        PlayTicket ticket = playTicketService.consume(ticketOf(result));
        assertThat(ticket.roomId()).isEqualTo(publishedId + ":v1:p7");
        assertThat(ticket.privateRoom()).isTrue();
    }

    @Test
    @DisplayName("비공개 방: 방 코드가 맞지 않거나 닫힌 방이면 404-1")
    @WithUserDetails("user2")
    void t13() throws Exception {
        when(roomManager.checkPrivateRoom(anyLong(), any(), anyInt()))
                .thenReturn(new RoomManager.PrivateRoomCheck(RoomManager.PrivateRoomCheck.Result.NOT_FOUND, null));

        issue("{\"gameAppId\": %d, \"roomCode\": \"ZZZZZZ\"}".formatted(publishedId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("비공개 방: 방이 꽉 찼으면 409-7")
    @WithUserDetails("user2")
    void t14() throws Exception {
        when(roomManager.checkPrivateRoom(anyLong(), any(), anyInt()))
                .thenReturn(new RoomManager.PrivateRoomCheck(RoomManager.PrivateRoomCheck.Result.FULL, null));

        issue("{\"gameAppId\": %d, \"roomCode\": \"AB23CD\"}".formatted(publishedId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-7"));
    }

    @Test
    @DisplayName("비공개 방: roomCode 는 테스트 플레이, 게임 없는 입장권, 같이 하기(roomId)와 함께 쓸 수 없다 (400-1)")
    @WithUserDetails("user1")
    void t15() throws Exception {
        issue("{\"gameAppId\": %d, \"draft\": true, \"roomCode\": \"AB23CD\"}".formatted(draftOnlyId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        issue("{\"roomCode\": \"AB23CD\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        issue("{\"gameAppId\": %d, \"roomId\": \"x\", \"roomCode\": \"AB23CD\"}".formatted(publishedId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        verify(roomManager, never()).checkPrivateRoom(anyLong(), any(), anyInt());
    }
}
