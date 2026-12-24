package com.back.domain.dm.message.controller;

import com.back.domain.dm.message.dto.DmMessageDto;
import com.back.domain.dm.message.service.DmService;
import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import jakarta.persistence.EntityManager;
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
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DM 보내기·기록 API. 실시간 전달(STOMP)은 DmDeliveryTest에서 확인한다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1DmControllerTest {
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
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private EntityManager entityManager;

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

    private ResultActions send(long memberId, String content) throws Exception {
        return mvc.perform(post("/api/v1/dm/" + memberId + "/messages")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("content", content)))).andDo(print());
    }

    private ResultActions getMessages(long memberId, String query) throws Exception {
        return mvc.perform(get("/api/v1/dm/" + memberId + "/messages" + query)).andDo(print());
    }

    @Test
    @DisplayName("친구에게 메시지를 보내면 저장되고 보낸 메시지를 돌려준다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        makeFriends(user1, user2);

        send(user2.getId(), "안녕, 같이 할래?")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.senderId").value(user1.getId()))
                .andExpect(jsonPath("$.data.receiverId").value(user2.getId()))
                .andExpect(jsonPath("$.data.content").value("안녕, 같이 할래?"))
                .andExpect(jsonPath("$.data.createdAt").isString());

        getMessages(user2.getId(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[0].content").value("안녕, 같이 할래?"));
    }

    @Test
    @DisplayName("친구가 아니면 보낼 수 없다 — 관계가 없거나, 요청만 보낸 상태")
    @WithUserDetails("user1")
    void t2() throws Exception {
        send(user2.getId(), "안녕")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-7"));

        // 요청만 보내고 아직 수락되지 않았다
        friendshipService.request(user1, user3.getId());

        send(user3.getId(), "안녕")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-7"));

        getMessages(user2.getId(), "").andExpect(jsonPath("$.data.messages", hasSize(0)));
        getMessages(user3.getId(), "").andExpect(jsonPath("$.data.messages", hasSize(0)));
    }

    @Test
    @DisplayName("자기 자신에게는 400-1, 없는 회원에게는 404-1")
    @WithUserDetails("user1")
    void t3() throws Exception {
        send(user1.getId(), "안녕").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        send(999_999, "안녕").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));

        getMessages(user1.getId(), "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        getMessages(999_999, "").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("내용이 비었거나, 공백뿐이거나, 500자를 넘거나, NUL 문자가 있으면 400-1. 500자까지는 된다")
    @WithUserDetails("user1")
    void t4() throws Exception {
        makeFriends(user1, user2);

        for (String bad : List.of("", "   ", "가".repeat(501), "안\u0000녕")) {
            send(user2.getId(), bad).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.resultCode").value("400-1"));
        }
        mvc.perform(post("/api/v1/dm/" + user2.getId() + "/messages")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        send(user2.getId(), "가".repeat(500)).andExpect(status().isCreated());
        // 줄바꿈과 이모지는 그대로 저장된다
        send(user2.getId(), "첫 줄\n둘째 줄 🎮").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.content").value("첫 줄\n둘째 줄 🎮"));
    }

    @Test
    @DisplayName("기록은 두 사람이 주고받은 것을 최근 것부터 주고, 둘 다 같은 대화를 본다")
    @WithUserDetails("user1")
    void t5() throws Exception {
        makeFriends(user1, user2);

        dmService.send(user1, user2.getId(), "하나");
        dmService.send(user2, user1.getId(), "둘");
        dmService.send(user1, user2.getId(), "셋");

        getMessages(user2.getId(), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.messages", hasSize(3)))
                .andExpect(jsonPath("$.data.messages[0].content").value("셋"))
                .andExpect(jsonPath("$.data.messages[1].content").value("둘"))
                .andExpect(jsonPath("$.data.messages[1].senderId").value(user2.getId()))
                .andExpect(jsonPath("$.data.messages[1].receiverId").value(user1.getId()))
                .andExpect(jsonPath("$.data.messages[2].content").value("하나"))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        // 상대(user2)가 조회해도 같은 대화
        assertThat(dmService.findMessages(user2, user1.getId(), null).messages())
                .extracting(DmMessageDto::content).containsExactly("셋", "둘", "하나");
    }

    @Test
    @DisplayName("다른 사람과의 대화는 섞이지 않고, 남들끼리의 대화는 볼 수 없다")
    @WithUserDetails("user1")
    void t6() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user1, user3);
        makeFriends(user2, user3);

        dmService.send(user1, user2.getId(), "1→2");
        dmService.send(user1, user3.getId(), "1→3");
        dmService.send(user2, user3.getId(), "2→3 비밀");

        getMessages(user2.getId(), "")
                .andExpect(jsonPath("$.data.messages", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[0].content").value("1→2"));
        // user1이 user3과의 대화를 열어도 user2와 user3의 대화는 나오지 않는다
        getMessages(user3.getId(), "")
                .andExpect(jsonPath("$.data.messages", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[0].content").value("1→3"));
    }

    @Test
    @DisplayName("30개씩 주고, nextCursor로 더 오래된 메시지를 이어 받는다. 겹치거나 빠지지 않는다")
    @WithUserDetails("user1")
    void t7() throws Exception {
        makeFriends(user1, user2);

        List<Long> sentIds = new ArrayList<>();
        for (int i = 1; i <= 65; i++) {
            Member sender = i % 2 == 0 ? user2 : user1;
            Member receiver = i % 2 == 0 ? user1 : user2;
            sentIds.add(dmService.send(sender, receiver.getId(), "메시지 " + i).id());
        }

        var first = dmService.findMessages(user1, user2.getId(), null);
        var second = dmService.findMessages(user1, user2.getId(), first.nextCursor());
        var third = dmService.findMessages(user1, user2.getId(), second.nextCursor());

        assertThat(first.messages()).hasSize(30);
        assertThat(second.messages()).hasSize(30);
        assertThat(third.messages()).hasSize(5);
        assertThat(third.nextCursor()).isNull();

        List<Long> readIds = new ArrayList<>();
        for (var page : List.of(first, second, third)) page.messages().forEach(m -> readIds.add(m.id()));
        assertThat(readIds).containsExactlyElementsOf(sentIds.reversed());

        // API로도 같은 쪽이 나온다
        getMessages(user2.getId(), "?cursor=" + first.nextCursor())
                .andExpect(jsonPath("$.data.messages", hasSize(30)))
                .andExpect(jsonPath("$.data.messages[0].content").value("메시지 35"))
                .andExpect(jsonPath("$.data.nextCursor").value(second.nextCursor()));
    }

    @Test
    @DisplayName("메시지가 딱 30개면 nextCursor가 null이고, cursor가 숫자가 아니거나 1보다 작으면 400-1")
    @WithUserDetails("user1")
    void t8() throws Exception {
        makeFriends(user1, user2);
        for (int i = 1; i <= 30; i++) dmService.send(user1, user2.getId(), "메시지 " + i);

        getMessages(user2.getId(), "")
                .andExpect(jsonPath("$.data.messages", hasSize(30)))
                .andExpect(jsonPath("$.data.nextCursor").value(nullValue()));

        getMessages(user2.getId(), "?cursor=0").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        getMessages(user2.getId(), "?cursor=abc").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("친구를 끊으면 더 보낼 수 없지만 지난 대화는 볼 수 있다")
    @WithUserDetails("user1")
    void t9() throws Exception {
        Friendship friendship = makeFriends(user1, user2);
        dmService.send(user2, user1.getId(), "예전 메시지");

        friendshipService.delete(friendship);

        send(user2.getId(), "아직 있어?").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-7"));
        getMessages(user2.getId(), "")
                .andExpect(jsonPath("$.data.messages", hasSize(1)))
                .andExpect(jsonPath("$.data.messages[0].content").value("예전 메시지"));
    }

    @Test
    @DisplayName("보낸 시각은 시간대를 붙여 내보낸다")
    @WithUserDetails("user1")
    void t10() throws Exception {
        makeFriends(user1, user2);
        long id = dmService.send(user1, user2.getId(), "시각 확인").id();

        // 메모리의 시각은 DB에 저장되며 자릿수가 줄 수 있어, DB에 저장된 값과 비교한다.
        // 같은 트랜잭션이라 방금 저장한 객체를 그대로 다시 쓰지 않게 비우고 DB에서 읽게 한다.
        entityManager.flush();
        entityManager.clear();
        var saved = jdbcTemplate.queryForObject(
                "select created_at from dm_message where id = ?", java.sql.Timestamp.class, id
        ).toLocalDateTime();
        String body = getMessages(user2.getId(), "").andReturn().getResponse().getContentAsString();
        String createdAt = mapper.readTree(body).path("data").path("messages").get(0).path("createdAt").asString();

        assertThat(createdAt).matches(".*(Z|[+-]\\d{2}:\\d{2})$");
        assertThat(OffsetDateTime.parse(createdAt).toInstant())
                .isEqualTo(saved.atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    @DisplayName("로그인하지 않으면 401-1")
    void t11() throws Exception {
        send(user2.getId(), "안녕").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
        getMessages(user2.getId(), "").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }
}
