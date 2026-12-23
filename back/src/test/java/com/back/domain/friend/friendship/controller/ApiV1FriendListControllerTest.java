package com.back.domain.friend.friendship.controller;

import com.back.domain.friend.friendship.dto.PlayingGameDto;
import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.friend.friendship.service.PlayingGameFinder;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.presence.PresenceService;
import org.junit.jupiter.api.BeforeEach;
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

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 친구 목록 API. 방 서버 대신 가짜 PlayingGameFinder를 등록해 "플레이 중인 게임"을 확인한다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1FriendListControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private MemberService memberService;
    @Autowired
    private FriendshipService friendshipService;
    @Autowired
    private PresenceService presenceService;

    // 방 서버가 등록할 빈 자리. 따로 정하지 않으면 아무도 플레이 중이 아니다. (빈 맵)
    @MockitoBean
    private PlayingGameFinder playingGameFinder;

    private Member user1;
    private Member user2;
    private Member user3;

    @BeforeEach
    void setUp() {
        user1 = memberService.findByUsername("user1").get();
        user2 = memberService.findByUsername("user2").get();
        user3 = memberService.findByUsername("user3").get();
    }

    private Friendship makeFriends(Member requester, Member receiver) {
        Friendship friendship = friendshipService.request(requester, receiver.getId());
        friendshipService.accept(friendship);

        return friendship;
    }

    private ResultActions getFriends(String query) throws Exception {
        return mvc.perform(get("/api/v1/friends" + query)).andDo(print());
    }

    @Test
    @DisplayName("친구 목록, 수락된 친구만 나온다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        Friendship friendship = makeFriends(user1, user2);
        // 아직 수락하지 않은 요청
        friendshipService.request(user1, user3.getId());

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("친구 목록입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].friendshipId").value(friendship.getId()))
                .andExpect(jsonPath("$.data.content[0].memberId").value(user2.getId()))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저2"))
                // 프로필 사진이 없는 회원은 MemberDto와 같이 기본 이미지가 나온다.
                .andExpect(jsonPath("$.data.content[0].profileImgUrl").value(user2.getProfileImgUrlOrDefault()))
                .andExpect(jsonPath("$.data.content[0].online").value(false))
                .andExpect(jsonPath("$.data.content[0].playingGame").doesNotExist())
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(1));
    }

    @Test
    @DisplayName("친구 목록, 받은 요청은 수락 전에는 나오지 않는다")
    @WithUserDetails("user3")
    void t2() throws Exception {
        friendshipService.request(user1, user3.getId());

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(0));
    }

    @Test
    @DisplayName("친구 목록, 요청을 받은 쪽에서 봐도 상대가 나온다")
    @WithUserDetails("user2")
    void t3() throws Exception {
        makeFriends(user1, user2);

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].memberId").value(user1.getId()))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저1"));
    }

    @Test
    @DisplayName("친구 목록, 방에 들어가 있는 친구는 플레이 중인 게임이 함께 나온다")
    @WithUserDetails("user1")
    void t4() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user3, user1);

        // user3만 방에 들어가 있다.
        when(playingGameFinder.findByMemberIds(List.of(user2.getId(), user3.getId())))
                .thenReturn(Map.of(user3.getId(), new PlayingGameDto(7, "끝말잇기 3D", "room-1")));

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].memberId").value(user2.getId()))
                .andExpect(jsonPath("$.data.content[0].playingGame").doesNotExist())
                .andExpect(jsonPath("$.data.content[1].memberId").value(user3.getId()))
                .andExpect(jsonPath("$.data.content[1].playingGame.gameAppId").value(7))
                .andExpect(jsonPath("$.data.content[1].playingGame.gameTitle").value("끝말잇기 3D"))
                .andExpect(jsonPath("$.data.content[1].playingGame.roomId").value("room-1"));
    }

    @Test
    @DisplayName("친구 목록, 친구 닉네임 순으로 나온다")
    @WithUserDetails("user2")
    void t5() throws Exception {
        // 관계를 만든 순서(유저3 먼저)와 회원이 low·high 어느 쪽인지와 상관없이 닉네임 순이어야 한다.
        makeFriends(user2, user3);
        makeFriends(user2, user1);

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저1"))
                .andExpect(jsonPath("$.data.content[1].nickname").value("유저3"));
    }

    @Test
    @DisplayName("친구 목록, 쪽을 나눠 받는다")
    @WithUserDetails("user1")
    void t6() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user1, user3);

        getFriends("?page=2&pageSize=1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저3"))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(1))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));
    }

    @Test
    @DisplayName("친구 목록, 친구가 없으면 빈 목록이고 방 서버에 묻지 않는다")
    @WithUserDetails("user1")
    void t7() throws Exception {
        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));

        verify(playingGameFinder, never()).findByMemberIds(any());
    }

    @Test
    @DisplayName("친구 목록, page나 pageSize가 범위를 벗어나면 400-1")
    @WithUserDetails("user1")
    void t8() throws Exception {
        getFriends("?page=0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        getFriends("?page=1001")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        getFriends("?pageSize=101")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("친구 목록, 로그인하지 않으면 401")
    void t9() throws Exception {
        getFriends("").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("친구 목록, 프로필 사진이 있는 친구는 그 사진이 나온다")
    @WithUserDetails("user1")
    void t10() throws Exception {
        user2.modify(user2.getName(), "https://example.com/user2.png");
        makeFriends(user1, user2);

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].profileImgUrl").value("https://example.com/user2.png"));
    }

    @Test
    @DisplayName("친구 목록, 방 서버가 실패해도 게임 정보 없이 목록은 나온다")
    @WithUserDetails("user1")
    void t11() throws Exception {
        makeFriends(user1, user2);

        when(playingGameFinder.findByMemberIds(any())).thenThrow(new IllegalStateException("방 서버 오류"));

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저2"))
                .andExpect(jsonPath("$.data.content[0].playingGame").doesNotExist());
    }

    @Test
    @DisplayName("친구 목록, 방 서버가 null을 돌려줘도 게임 정보 없이 목록은 나온다")
    @WithUserDetails("user1")
    void t12() throws Exception {
        makeFriends(user1, user2);

        when(playingGameFinder.findByMemberIds(any())).thenReturn(null);

        getFriends("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].playingGame").doesNotExist());
    }

    @Test
    @DisplayName("친구 목록, 접속해 있는 친구는 online이 true다 (STOMP 연결이 있는 친구)")
    @WithUserDetails("user1")
    void t13() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user1, user3);
        // 실제 STOMP 연결 대신, 연결이 생겼을 때 부르는 메서드로 user2만 접속한 상태를 만든다
        presenceService.connected("t13-user2", user2.getId());

        try {
            getFriends("")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content[0].memberId").value(user2.getId()))
                    .andExpect(jsonPath("$.data.content[0].online").value(true))
                    .andExpect(jsonPath("$.data.content[1].memberId").value(user3.getId()))
                    .andExpect(jsonPath("$.data.content[1].online").value(false));
        } finally {
            presenceService.disconnected("t13-user2");
        }
    }
}
