package com.back.domain.friend.friendship.controller;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.entity.FriendshipStatus;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1FriendControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private MemberService memberService;
    @Autowired
    private FriendshipService friendshipService;
    @Autowired
    private FriendshipRepository friendshipRepository;

    private Member user1;
    private Member user2;
    private Member user3;

    @BeforeEach
    void setUp() {
        user1 = memberService.findByUsername("user1").get();
        user2 = memberService.findByUsername("user2").get();
        user3 = memberService.findByUsername("user3").get();
    }

    private ResultActions requestFriend(long memberId) throws Exception {
        return requestFriend("""
                {"memberId": %d}
                """.formatted(memberId));
    }

    private ResultActions requestFriend(String body) throws Exception {
        return mvc
                .perform(
                        post("/api/v1/friends/requests")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andDo(print());
    }

    private ResultActions accept(long id) throws Exception {
        return mvc.perform(post("/api/v1/friends/requests/%d/accept".formatted(id))).andDo(print());
    }

    private ResultActions reject(long id) throws Exception {
        return mvc.perform(post("/api/v1/friends/requests/%d/reject".formatted(id))).andDo(print());
    }

    private ResultActions deleteFriend(long id) throws Exception {
        return mvc.perform(delete("/api/v1/friends/%d".formatted(id))).andDo(print());
    }

    // 이미 친구인 관계를 만든다.
    private Friendship acceptedFriendship(Member requester, Member receiver) {
        Friendship friendship = friendshipService.request(requester, receiver.getId());
        friendshipService.accept(friendship);

        return friendship;
    }


    @Test
    @DisplayName("친구 요청")
    @WithUserDetails("user1")
    void t1() throws Exception {
        requestFriend(user2.getId())
                .andExpect(handler().handlerType(ApiV1FriendController.class))
                .andExpect(handler().methodName("request"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.msg").value("유저2님에게 친구 요청을 보냈습니다."))
                // data는 친구 요청 ID 하나다. (API 명세)
                .andExpect(jsonPath("$.data").isNumber());

        Friendship friendship = friendshipService.findByMembers(user1.getId(), user2.getId()).get();

        // 응답의 ID로 수락·거절·삭제를 부를 수 있어야 한다.
        mvc.perform(post("/api/v1/friends/requests").contentType(MediaType.APPLICATION_JSON).content("""
                        {"memberId": %d}
                        """.formatted(user3.getId())))
                .andExpect(jsonPath("$.data").value(friendshipService.findByMembers(user1.getId(), user3.getId()).get().getId()));

        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.PENDING);
        assertThat(friendship.getRequester()).isEqualTo(user1);
    }

    @Test
    @DisplayName("친구 요청, id가 큰 회원이 요청해도 작은 id가 memberLow에 저장된다")
    @WithUserDetails("user2")
    void t2() throws Exception {
        requestFriend(user1.getId())
                .andExpect(status().isCreated());

        Friendship friendship = friendshipRepository.findAll().get(0);

        assertThat(friendship.getMemberLow()).isEqualTo(user1);
        assertThat(friendship.getMemberHigh()).isEqualTo(user2);
        assertThat(friendship.getRequester()).isEqualTo(user2);
    }

    @Test
    @DisplayName("친구 요청, 자기 자신에게는 보낼 수 없다 400-1")
    @WithUserDetails("user1")
    void t3() throws Exception {
        requestFriend(user1.getId())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value("자기 자신에게는 친구 요청을 보낼 수 없습니다."));

        assertThat(friendshipRepository.count()).isZero();
    }

    @Test
    @DisplayName("친구 요청, 없는 회원이면 404-1")
    @WithUserDetails("user1")
    void t4() throws Exception {
        requestFriend(999_999)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("친구 요청, 이미 보낸 요청이 있으면 409-4")
    @WithUserDetails("user1")
    void t5() throws Exception {
        friendshipService.request(user1, user2.getId());

        requestFriend(user2.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-4"))
                .andExpect(jsonPath("$.msg").value("이미 친구 요청을 보냈습니다."));

        assertThat(friendshipRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("친구 요청, 상대가 먼저 요청한 상태에서 다시 요청해도 관계는 한 줄만 저장된다 409-4")
    @WithUserDetails("user2")
    void t6() throws Exception {
        // A(user1)가 B(user2)에게 요청한 상태
        Friendship friendship = friendshipService.request(user1, user2.getId());

        // B가 A에게 다시 요청한다.
        requestFriend(user1.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-4"))
                .andExpect(jsonPath("$.msg").value("상대가 먼저 보낸 친구 요청이 있습니다. 받은 요청을 수락해 주세요."));

        assertThat(friendshipRepository.count()).isEqualTo(1);
        // 먼저 보낸 요청은 그대로다. (자동으로 수락되거나 요청한 사람이 바뀌지 않는다)
        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.PENDING);
        assertThat(friendship.getRequester()).isEqualTo(user1);
    }

    @Test
    @DisplayName("친구 요청, 이미 친구면 409-3")
    @WithUserDetails("user1")
    void t7() throws Exception {
        acceptedFriendship(user2, user1);

        requestFriend(user2.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-3"))
                .andExpect(jsonPath("$.msg").value("이미 친구입니다."));
    }

    @Test
    @DisplayName("친구 요청, memberId가 없거나 양수가 아니면 400-1")
    @WithUserDetails("user1")
    void t8() throws Exception {
        requestFriend("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        requestFriend(0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("친구 요청, 로그인하지 않으면 401")
    void t9() throws Exception {
        requestFriend(user2.getId())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }


    @Test
    @DisplayName("친구 요청 수락")
    @WithUserDetails("user2")
    void t10() throws Exception {
        Friendship friendship = friendshipService.request(user1, user2.getId());

        accept(friendship.getId())
                .andExpect(handler().handlerType(ApiV1FriendController.class))
                .andExpect(handler().methodName("accept"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("유저1님과 친구가 되었습니다."))
                .andExpect(jsonPath("$.data").doesNotExist());

        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.ACCEPTED);
    }

    @Test
    @DisplayName("친구 요청 수락, 요청한 사람은 자기 요청을 수락할 수 없다 403-2")
    @WithUserDetails("user1")
    void t11() throws Exception {
        Friendship friendship = friendshipService.request(user1, user2.getId());

        accept(friendship.getId())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"))
                .andExpect(jsonPath("$.msg").value("받은 친구 요청만 수락할 수 있습니다."));

        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.PENDING);
    }

    @Test
    @DisplayName("친구 요청 수락, 관계없는 회원은 수락할 수 없다 403-2")
    @WithUserDetails("user3")
    void t12() throws Exception {
        Friendship friendship = friendshipService.request(user1, user2.getId());

        accept(friendship.getId())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(friendship.getStatus()).isEqualTo(FriendshipStatus.PENDING);
    }

    @Test
    @DisplayName("친구 요청 수락, 이미 친구면 409-3")
    @WithUserDetails("user2")
    void t13() throws Exception {
        Friendship friendship = acceptedFriendship(user1, user2);

        accept(friendship.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-3"));
    }

    @Test
    @DisplayName("친구 요청 수락, 없는 요청이면 404-1")
    @WithUserDetails("user2")
    void t14() throws Exception {
        accept(999_999)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }


    @Test
    @DisplayName("친구 요청 거절, 요청이 지워져서 다시 요청할 수 있다")
    @WithUserDetails("user2")
    void t15() throws Exception {
        Friendship friendship = friendshipService.request(user1, user2.getId());

        reject(friendship.getId())
                .andExpect(handler().handlerType(ApiV1FriendController.class))
                .andExpect(handler().methodName("reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("유저1님의 친구 요청을 거절했습니다."));

        assertThat(friendshipRepository.count()).isZero();

        // 거절당한 사람이 다시 요청할 수 있다.
        assertThat(friendshipService.request(user1, user2.getId()).getStatus()).isEqualTo(FriendshipStatus.PENDING);
    }

    @Test
    @DisplayName("친구 요청 거절, 요청한 사람과 관계없는 회원은 거절할 수 없다 403-2")
    @WithUserDetails("user1")
    void t16() throws Exception {
        // user1이 보낸 요청과, user1과 관계없는 요청
        Friendship sent = friendshipService.request(user1, user2.getId());
        Friendship others = friendshipService.request(user2, user3.getId());

        for (Friendship friendship : new Friendship[]{sent, others}) {
            reject(friendship.getId())
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.resultCode").value("403-2"))
                    .andExpect(jsonPath("$.msg").value("받은 친구 요청만 거절할 수 있습니다."));
        }

        assertThat(friendshipRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("친구 요청 거절, 이미 친구면 409-3이고 친구 관계는 그대로다")
    @WithUserDetails("user2")
    void t17() throws Exception {
        Friendship friendship = acceptedFriendship(user1, user2);

        reject(friendship.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-3"));

        assertThat(friendshipRepository.count()).isEqualTo(1);
    }


    @Test
    @DisplayName("친구 삭제, 요청을 받았던 쪽도 삭제할 수 있다")
    @WithUserDetails("user2")
    void t18() throws Exception {
        Friendship friendship = acceptedFriendship(user1, user2);

        deleteFriend(friendship.getId())
                .andExpect(handler().handlerType(ApiV1FriendController.class))
                .andExpect(handler().methodName("delete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("친구를 삭제했습니다."));

        assertThat(friendshipRepository.count()).isZero();
    }

    @Test
    @DisplayName("친구 삭제, 요청했던 쪽도 삭제할 수 있다")
    @WithUserDetails("user1")
    void t19() throws Exception {
        Friendship friendship = acceptedFriendship(user1, user2);

        deleteFriend(friendship.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msg").value("친구를 삭제했습니다."));

        assertThat(friendshipRepository.count()).isZero();
    }

    @Test
    @DisplayName("보낸 요청 취소, 수락 전인 요청을 요청한 사람이 지운다")
    @WithUserDetails("user1")
    void t20() throws Exception {
        Friendship friendship = friendshipService.request(user1, user2.getId());

        deleteFriend(friendship.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("친구 요청을 삭제했습니다."));

        assertThat(friendshipRepository.count()).isZero();
    }

    @Test
    @DisplayName("친구 삭제, 관계없는 회원은 삭제할 수 없다 403-2")
    @WithUserDetails("user3")
    void t21() throws Exception {
        Friendship friendship = acceptedFriendship(user1, user2);

        deleteFriend(friendship.getId())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"))
                .andExpect(jsonPath("$.msg").value("본인의 친구 관계만 삭제할 수 있습니다."));

        assertThat(friendshipRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("친구 삭제, 없는 관계면 404-1")
    @WithUserDetails("user1")
    void t22() throws Exception {
        deleteFriend(999_999)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("수락·거절·삭제, 로그인하지 않으면 401")
    void t23() throws Exception {
        Friendship friendship = friendshipService.request(user1, user2.getId());

        accept(friendship.getId()).andExpect(status().isUnauthorized());
        reject(friendship.getId()).andExpect(status().isUnauthorized());
        deleteFriend(friendship.getId()).andExpect(status().isUnauthorized());

        assertThat(friendshipRepository.count()).isEqualTo(1);
    }
}
