package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;

import static org.mockito.ArgumentMatchers.anyLong;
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
class ApiV1RoomControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    MemberService memberService;
    /**
     * 실제로 방을 여는 것(코드, 유지 시간, 같은 회원의 두 번째 요청)은 PlaySocketPrivateRoomTest 에서 본다.
     * 여기서는 로그인한 회원으로 방을 만들고 응답이 맞게 나가는지만 본다
     */
    @MockitoBean
    RoomManager roomManager;

    ResultActions create(long gameAppId) throws Exception {
        return mvc.perform(post("/api/v1/game-apps/%d/rooms".formatted(gameAppId))).andDo(print());
    }

    @Test
    @DisplayName("비공개 방을 만들면, 로그인한 회원 이름으로 방을 열고 방 ID와 6자리 방 코드를 준다")
    @WithUserDetails("user2")
    void t1() throws Exception {
        Member user2 = memberService.findByUsername("user2").get();
        when(roomManager.createPrivateRoom(3L, user2.getId())).thenReturn(new RoomManager.PrivateRoom("3:v1:p5", "AB23CD"));

        create(3)
                .andExpect(handler().handlerType(ApiV1RoomController.class))
                .andExpect(handler().methodName("create"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.roomId").value("3:v1:p5"))
                .andExpect(jsonPath("$.data.roomCode").value("AB23CD"));
    }

    @Test
    @DisplayName("발행 전이거나 비공개 처리됐거나 없는 게임에는 비공개 방을 만들 수 없다 (404-1)")
    @WithUserDetails("user2")
    void t2() throws Exception {
        when(roomManager.createPrivateRoom(anyLong(), anyLong())).thenThrow(new NoSuchElementException());

        create(999999)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("로그인하지 않으면 비공개 방을 만들 수 없다 (401-1)")
    void t3() throws Exception {
        create(3)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));

        verify(roomManager, never()).createPrivateRoom(anyLong(), anyLong());
    }
}
