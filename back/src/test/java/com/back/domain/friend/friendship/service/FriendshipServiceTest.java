package com.back.domain.friend.friendship.service;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
public class FriendshipServiceTest {
    @Autowired
    private FriendshipService friendshipService;
    @Autowired
    private FriendshipRepository friendshipRepository;
    @Autowired
    private MemberService memberService;

    private Member user1;
    private Member user2;

    @BeforeEach
    void setUp() {
        user1 = memberService.findByUsername("user1").get();
        user2 = memberService.findByUsername("user2").get();
    }

    @Test
    @DisplayName("같은 두 사람의 관계를 방향만 바꿔 한 번 더 저장하면 DB 유니크 제약이 막는다")
    void t1() {
        friendshipRepository.saveAndFlush(new Friendship(user1, user2));

        // 서비스의 사전 확인을 거치지 않고 바로 저장한다. 두 사람이 동시에 서로에게 요청해 확인을 둘 다 통과한 상황과 같다.
        Throwable thrown = catchThrowable(() -> friendshipRepository.saveAndFlush(new Friendship(user2, user1)));

        assertThat(thrown).isInstanceOf(DataIntegrityViolationException.class);
        // 서비스는 이 예외를 제약 이름으로 알아보고 409-4로 바꾼다.
        assertThat(FriendshipService.isMemberPairUniqueViolation(thrown)).isTrue();
    }

    @Test
    @DisplayName("유니크 제약 위반이 아닌 예외는 중복 요청으로 보지 않는다")
    void t2() {
        assertThat(FriendshipService.isMemberPairUniqueViolation(new DataIntegrityViolationException("다른 무결성 오류")))
                .isFalse();
    }

    @Test
    @DisplayName("두 회원의 관계는 어느 쪽 id를 먼저 넘겨도 찾는다")
    void t3() {
        Friendship friendship = friendshipService.request(user2, user1.getId());

        assertThat(friendshipService.findByMembers(user1.getId(), user2.getId())).contains(friendship);
        assertThat(friendshipService.findByMembers(user2.getId(), user1.getId())).contains(friendship);
    }
}
