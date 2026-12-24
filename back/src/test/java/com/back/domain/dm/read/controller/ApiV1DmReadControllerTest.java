package com.back.domain.dm.read.controller;

import com.back.domain.dm.message.service.DmService;
import com.back.domain.friend.friendship.entity.Friendship;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DM 안 읽은 개수·읽음 표시 API. 로그인한 회원은 user1이고, user2·user3이 보낸 메시지를 받는다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1DmReadControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private MemberService memberService;
    @Autowired
    private FriendshipService friendshipService;
    @Autowired
    private DmService dmService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    /** 메시지를 보내고 그 id를 돌려준다. */
    private long send(Member sender, Member receiver, String content) {
        return dmService.send(sender, receiver.getId(), content).id();
    }

    private ResultActions getUnread() throws Exception {
        return mvc.perform(get("/api/v1/dm/unread")).andDo(print());
    }

    private ResultActions markRead(long memberId, String body) throws Exception {
        return mvc.perform(put("/api/v1/dm/" + memberId + "/read")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)).andDo(print());
    }

    private ResultActions markRead(long memberId, long messageId) throws Exception {
        return markRead(memberId, "{\"messageId\": " + messageId + "}");
    }

    @Test
    @DisplayName("받은 메시지는 읽기 전에는 그 상대의 안 읽은 개수에 들어간다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user3, user1);
        send(user2, user1, "하나");
        send(user2, user1, "둘");
        send(user3, user1, "셋");

        getUnread()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.counts", hasSize(2)))
                .andExpect(jsonPath("$.data.counts[0].memberId").value(user2.getId()))
                .andExpect(jsonPath("$.data.counts[0].count").value(2))
                .andExpect(jsonPath("$.data.counts[1].memberId").value(user3.getId()))
                .andExpect(jsonPath("$.data.counts[1].count").value(1));
    }

    @Test
    @DisplayName("내가 보낸 메시지는 안 읽은 개수에 들어가지 않는다")
    @WithUserDetails("user1")
    void t2() throws Exception {
        makeFriends(user1, user2);
        send(user1, user2, "내가 보냄");
        send(user1, user2, "또 보냄");

        getUnread()
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.counts", hasSize(0)));
    }

    @Test
    @DisplayName("메시지도 친구도 없으면 0이다")
    @WithUserDetails("user1")
    void t3() throws Exception {
        getUnread()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.counts", hasSize(0)));
    }

    @Test
    @DisplayName("읽음으로 표시하면 그 상대의 안 읽은 개수가 0이 되고, 다른 상대의 개수는 그대로다")
    @WithUserDetails("user1")
    void t4() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user1, user3);
        send(user2, user1, "하나");
        long last = send(user2, user1, "둘");
        send(user3, user1, "셋");

        markRead(user2.getId(), last)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.memberId").value(user2.getId()))
                .andExpect(jsonPath("$.data.lastReadMessageId").value(last))
                .andExpect(jsonPath("$.data.unreadCount").value(0));

        getUnread()
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.counts", hasSize(1)))
                .andExpect(jsonPath("$.data.counts[0].memberId").value(user3.getId()));
    }

    @Test
    @DisplayName("읽은 곳은 DB에 저장된다 (다시 로그인해도 유지된다)")
    @WithUserDetails("user1")
    void t5() throws Exception {
        makeFriends(user1, user2);
        long last = send(user2, user1, "하나");

        markRead(user2.getId(), last);

        Long stored = jdbcTemplate.queryForObject(
                "select last_read_message_id from dm_read where member_id = ? and other_member_id = ?",
                Long.class, user1.getId(), user2.getId()
        );
        assertThat(stored).isEqualTo(last);
    }

    @Test
    @DisplayName("중간까지만 읽음으로 표시하면 그 뒤의 메시지가 안 읽은 것으로 남는다")
    @WithUserDetails("user1")
    void t6() throws Exception {
        makeFriends(user1, user2);
        long first = send(user2, user1, "하나");
        send(user2, user1, "둘");
        send(user2, user1, "셋");

        markRead(user2.getId(), first)
                .andExpect(jsonPath("$.data.lastReadMessageId").value(first))
                .andExpect(jsonPath("$.data.unreadCount").value(2));
    }

    @Test
    @DisplayName("읽은 뒤에 새로 온 메시지는 다시 안 읽은 개수에 들어간다")
    @WithUserDetails("user1")
    void t7() throws Exception {
        makeFriends(user1, user2);
        long last = send(user2, user1, "하나");
        markRead(user2.getId(), last);

        send(user2, user1, "새 메시지");

        getUnread()
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.counts[0].count").value(1));
    }

    @Test
    @DisplayName("읽은 곳은 뒤로 가지 않는다: 더 오래된 id를 보내도 그대로다")
    @WithUserDetails("user1")
    void t8() throws Exception {
        makeFriends(user1, user2);
        long first = send(user2, user1, "하나");
        long last = send(user2, user1, "둘");
        markRead(user2.getId(), last);

        markRead(user2.getId(), first)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastReadMessageId").value(last))
                .andExpect(jsonPath("$.data.unreadCount").value(0));
    }

    @Test
    @DisplayName("아직 없는 큰 id를 보내도 지금 있는 메시지까지만 읽은 것이 된다 (앞으로 올 메시지를 미리 읽을 수 없다)")
    @WithUserDetails("user1")
    void t9() throws Exception {
        makeFriends(user1, user2);
        long last = send(user2, user1, "하나");

        markRead(user2.getId(), Long.MAX_VALUE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastReadMessageId").value(last));

        send(user2, user1, "나중에 온 메시지");

        getUnread().andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    @DisplayName("다른 대화의 메시지 id를 보내면, 이 대화에서 그 id 이하인 메시지까지만 읽은 것이 된다")
    @WithUserDetails("user1")
    void t10() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user1, user3);
        long fromUser2 = send(user2, user1, "하나");
        long fromUser3 = send(user3, user1, "다른 대화");
        send(user2, user1, "둘");

        markRead(user2.getId(), fromUser3)
                .andExpect(jsonPath("$.data.lastReadMessageId").value(fromUser2))
                .andExpect(jsonPath("$.data.unreadCount").value(1));

        // user3과의 대화는 읽은 것이 아니다
        getUnread().andExpect(jsonPath("$.data.total").value(2));
    }

    @Test
    @DisplayName("내가 보낸 메시지의 id로도 읽음 표시를 할 수 있다 (화면의 마지막 메시지가 내 것일 때)")
    @WithUserDetails("user1")
    void t11() throws Exception {
        makeFriends(user1, user2);
        send(user2, user1, "하나");
        long mine = send(user1, user2, "답장");

        markRead(user2.getId(), mine)
                .andExpect(jsonPath("$.data.lastReadMessageId").value(mine))
                .andExpect(jsonPath("$.data.unreadCount").value(0));
    }

    @Test
    @DisplayName("주고받은 메시지가 없는 상대를 읽음으로 표시하면 아무것도 저장하지 않는다")
    @WithUserDetails("user1")
    void t12() throws Exception {
        makeFriends(user1, user2);

        markRead(user2.getId(), 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastReadMessageId").value(nullValue()))
                .andExpect(jsonPath("$.data.unreadCount").value(0));

        Integer rows = jdbcTemplate.queryForObject("select count(*) from dm_read", Integer.class);
        assertThat(rows).isZero();
    }

    @Test
    @DisplayName("내가 읽음으로 표시해도 상대의 안 읽은 개수는 바뀌지 않는다")
    @WithUserDetails("user1")
    void t13() throws Exception {
        makeFriends(user1, user2);
        long fromUser2 = send(user2, user1, "하나");
        long mine = send(user1, user2, "답장");

        markRead(user2.getId(), mine);

        Integer unreadOfUser2 = jdbcTemplate.queryForObject(
                "select count(*) from dm_message where receiver_id = ? and id > ?",
                Integer.class, user2.getId(), fromUser2
        );
        Integer readRowsOfUser2 = jdbcTemplate.queryForObject(
                "select count(*) from dm_read where member_id = ?", Integer.class, user2.getId()
        );
        assertThat(unreadOfUser2).isEqualTo(1);
        assertThat(readRowsOfUser2).isZero();
    }

    @Test
    @DisplayName("친구를 끊은 상대의 메시지는 세지 않는다")
    @WithUserDetails("user1")
    void t14() throws Exception {
        Friendship friendship = makeFriends(user1, user2);
        send(user2, user1, "하나");

        friendshipService.delete(friendship);

        getUnread()
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.counts", hasSize(0)));
    }

    @Test
    @DisplayName("친구를 끊은 상대와의 대화도 읽음으로 표시할 수 있다")
    @WithUserDetails("user1")
    void t15() throws Exception {
        Friendship friendship = makeFriends(user1, user2);
        long last = send(user2, user1, "하나");
        friendshipService.delete(friendship);

        markRead(user2.getId(), last)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lastReadMessageId").value(last));
    }

    @Test
    @DisplayName("자기 자신이면 400-1, 없는 회원이면 404-1")
    @WithUserDetails("user1")
    void t16() throws Exception {
        markRead(user1.getId(), 1)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        markRead(999_999_999L, 1)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("messageId가 없거나 1보다 작으면 400-1")
    @WithUserDetails("user1")
    void t17() throws Exception {
        makeFriends(user1, user2);

        markRead(user2.getId(), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        markRead(user2.getId(), 0)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("로그인하지 않으면 401-1")
    void t18() throws Exception {
        getUnread().andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
        markRead(user2.getId(), 1).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }
}
