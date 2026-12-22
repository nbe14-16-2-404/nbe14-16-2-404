package com.back.domain.friend.friendship.controller;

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
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 받은 요청·보낸 요청 목록과 친구로 추가할 회원 검색 API.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1FriendQueryControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private MemberService memberService;
    @Autowired
    private FriendshipService friendshipService;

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

    private ResultActions getReceived(String query) throws Exception {
        return mvc.perform(get("/api/v1/friends/requests/received" + query)).andDo(print());
    }

    private ResultActions getSent(String query) throws Exception {
        return mvc.perform(get("/api/v1/friends/requests/sent" + query)).andDo(print());
    }

    private ResultActions search(String nickname) throws Exception {
        return mvc.perform(get("/api/v1/friends/search").param("nickname", nickname)).andDo(print());
    }

    @Test
    @DisplayName("받은 요청 목록, 아직 수락하지 않은 받은 요청만 최근에 받은 순으로 나온다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        Friendship fromUser2 = friendshipService.request(user2, user1.getId());
        Friendship fromUser3 = friendshipService.request(user3, user1.getId());

        getReceived("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("받은 친구 요청 목록입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].requestId").value(fromUser3.getId()))
                .andExpect(jsonPath("$.data.content[0].memberId").value(user3.getId()))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저3"))
                .andExpect(jsonPath("$.data.content[0].profileImgUrl").value(user3.getProfileImgUrlOrDefault()))
                .andExpect(jsonPath("$.data.content[0].createdAt").exists())
                .andExpect(jsonPath("$.data.content[1].requestId").value(fromUser2.getId()))
                .andExpect(jsonPath("$.data.content[1].nickname").value("유저2"))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2));
    }

    @Test
    @DisplayName("받은 요청 목록, 내가 보낸 요청과 이미 수락한 요청은 나오지 않는다")
    @WithUserDetails("user1")
    void t2() throws Exception {
        friendshipService.request(user1, user2.getId());
        makeFriends(user3, user1);

        getReceived("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    @DisplayName("보낸 요청 목록, 상대가 아직 수락하지 않은 보낸 요청만 최근에 보낸 순으로 나온다")
    @WithUserDetails("user2")
    void t3() throws Exception {
        // user2는 user1보다 id가 크고 user3보다 작다. 받는 사람이 low·high 어느 쪽이든 나와야 한다.
        Friendship toUser1 = friendshipService.request(user2, user1.getId());
        Friendship toUser3 = friendshipService.request(user2, user3.getId());

        getSent("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msg").value("보낸 친구 요청 목록입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].requestId").value(toUser3.getId()))
                .andExpect(jsonPath("$.data.content[0].memberId").value(user3.getId()))
                .andExpect(jsonPath("$.data.content[0].nickname").value("유저3"))
                .andExpect(jsonPath("$.data.content[1].requestId").value(toUser1.getId()))
                .andExpect(jsonPath("$.data.content[1].memberId").value(user1.getId()))
                .andExpect(jsonPath("$.data.content[1].nickname").value("유저1"));
    }

    @Test
    @DisplayName("보낸 요청 목록, 내가 받은 요청과 상대가 수락한 요청은 나오지 않는다")
    @WithUserDetails("user2")
    void t4() throws Exception {
        friendshipService.request(user1, user2.getId());
        makeFriends(user2, user3);

        getSent("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    @DisplayName("받은·보낸 요청 목록, 쪽을 나눠 받는다")
    @WithUserDetails("user1")
    void t5() throws Exception {
        Friendship fromUser2 = friendshipService.request(user2, user1.getId());
        friendshipService.request(user3, user1.getId());

        getReceived("?page=2&pageSize=1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].requestId").value(fromUser2.getId()))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));

        getReceived("?page=0").andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));
        getSent("?pageSize=101").andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("회원 검색, 닉네임에 검색어가 들어간 회원이 나오고 똑같은 닉네임이 먼저 나온다")
    @WithUserDetails("user1")
    void t6() throws Exception {
        Member contains = memberService.join("fsearch1", "1234", "새단짝");
        Member startsWith = memberService.join("fsearch2", "1234", "단짝하나");
        Member exact = memberService.join("fsearch3", "1234", "단짝");
        memberService.join("fsearch4", "1234", "남남");

        search("단짝")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("회원 검색 결과입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(3))
                .andExpect(jsonPath("$.data.content[0].memberId").value(exact.getId()))
                .andExpect(jsonPath("$.data.content[0].nickname").value("단짝"))
                .andExpect(jsonPath("$.data.content[0].profileImgUrl").value(exact.getProfileImgUrlOrDefault()))
                .andExpect(jsonPath("$.data.content[0].relation").value("NONE"))
                .andExpect(jsonPath("$.data.content[0].friendshipId").doesNotExist())
                .andExpect(jsonPath("$.data.content[1].memberId").value(startsWith.getId()))
                .andExpect(jsonPath("$.data.content[2].memberId").value(contains.getId()))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3));
    }

    @Test
    @DisplayName("회원 검색, 본인은 나오지 않는다")
    @WithUserDetails("user1")
    void t7() throws Exception {
        search("유저")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].memberId", hasItem((int) user2.getId())))
                .andExpect(jsonPath("$.data.content[*].memberId", hasItem((int) user3.getId())))
                .andExpect(jsonPath("$.data.content[*].memberId", everyItem(not((int) user1.getId()))));
    }

    @Test
    @DisplayName("회원 검색, 찾은 회원과 나의 관계가 함께 나온다")
    @WithUserDetails("user1")
    void t8() throws Exception {
        Member friend = memberService.join("fsearch1", "1234", "단짝친구");
        Member sent = memberService.join("fsearch2", "1234", "단짝보냄");
        Member received = memberService.join("fsearch3", "1234", "단짝받음");
        memberService.join("fsearch4", "1234", "단짝남남");

        Friendship friendship = makeFriends(user1, friend);
        Friendship sentRequest = friendshipService.request(user1, sent.getId());
        Friendship receivedRequest = friendshipService.request(received, user1.getId());

        // 닉네임 순: 단짝남남, 단짝받음, 단짝보냄, 단짝친구
        search("단짝")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(4))
                .andExpect(jsonPath("$.data.content[0].relation").value("NONE"))
                .andExpect(jsonPath("$.data.content[0].friendshipId").doesNotExist())
                .andExpect(jsonPath("$.data.content[1].relation").value("REQUEST_RECEIVED"))
                .andExpect(jsonPath("$.data.content[1].friendshipId").value(receivedRequest.getId()))
                .andExpect(jsonPath("$.data.content[2].relation").value("REQUEST_SENT"))
                .andExpect(jsonPath("$.data.content[2].friendshipId").value(sentRequest.getId()))
                .andExpect(jsonPath("$.data.content[3].relation").value("FRIEND"))
                .andExpect(jsonPath("$.data.content[3].friendshipId").value(friendship.getId()));
    }

    @Test
    @DisplayName("회원 검색, 영문 대소문자를 가리지 않고 앞뒤 공백은 뺀다")
    @WithUserDetails("user1")
    void t9() throws Exception {
        Member member = memberService.join("fsearch1", "1234", "WordBuddy");
        // 닉네임 순으로는 WordBuddy보다 앞이다.
        Member longer = memberService.join("fsearch2", "1234", "AWordBuddy");

        // 대소문자만 다른 똑같은 닉네임도 맨 앞에 나온다.
        search("  wordbuddy ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].memberId").value(member.getId()))
                .andExpect(jsonPath("$.data.content[1].memberId").value(longer.getId()));
    }

    @Test
    @DisplayName("회원 검색, %와 _는 그 글자 그대로 찾는다 (모든 회원이 나오지 않는다)")
    @WithUserDetails("user1")
    void t10() throws Exception {
        Member member = memberService.join("fsearch1", "1234", "100%_확률");

        search("%_").andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].memberId").value(member.getId()));
        search("0%_확").andExpect(jsonPath("$.data.content.length()").value(1));
        // %와 _가 아무 글자와 맞는다면 아래 검색에도 회원이 나온다.
        search("%%").andExpect(jsonPath("$.data.content.length()").value(0));
        search("__").andExpect(jsonPath("$.data.content.length()").value(0));
        search("0_확").andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    @DisplayName("회원 검색, 운영 계정(관리자·시스템)은 나오지 않는다")
    @WithUserDetails("user1")
    void t13() throws Exception {
        search("관리자").andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(0));
        search("시스템").andExpect(status().isOk()).andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    @DisplayName("회원 검색, 검색어 길이는 앞뒤 공백을 빼고 센다")
    @WithUserDetails("user1")
    void t14() throws Exception {
        search(" " + "가".repeat(30) + " ").andExpect(status().isOk());
        // 공백을 빼면 한 글자
        search(" 유 ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("회원 검색, 검색어가 없거나 비었거나 한 글자거나 너무 길면 400-1")
    @WithUserDetails("user1")
    void t11() throws Exception {
        mvc.perform(get("/api/v1/friends/search")).andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        search("   ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        search("유")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        search("가".repeat(31))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("받은·보낸 요청 목록과 회원 검색, 로그인하지 않으면 401")
    void t12() throws Exception {
        getReceived("").andExpect(status().isUnauthorized());
        getSent("").andExpect(status().isUnauthorized());
        search("유저").andExpect(status().isUnauthorized());
    }
}
