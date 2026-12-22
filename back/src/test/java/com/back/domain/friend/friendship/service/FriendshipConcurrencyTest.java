package com.back.domain.friend.friendship.service;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * 한 요청이 관계를 읽은 뒤 바꾸기 전에 다른 요청이 같은 행을 지우는 상황을 확인한다.
 * 트랜잭션 두 개가 실제로 커밋되어야 해서 클래스에 @Transactional을 붙이지 않고, 만든 데이터는 직접 지운다.
 */
@ActiveProfiles("test")
@SpringBootTest
public class FriendshipConcurrencyTest {
    @Autowired
    private FriendshipService friendshipService;
    @Autowired
    private FriendshipRepository friendshipRepository;
    @Autowired
    private MemberService memberService;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private long friendshipId;

    @BeforeEach
    void setUp() {
        Member user1 = memberService.findByUsername("user1").get();
        Member user2 = memberService.findByUsername("user2").get();

        friendshipId = friendshipService.request(user1, user2.getId()).getId();
    }

    @AfterEach
    void tearDown() {
        friendshipRepository.deleteAll();
    }

    @Test
    @DisplayName("수락하는 사이에 상대가 요청을 취소하면 409-5")
    void t1() {
        Throwable thrown = catchThrowable(() -> changeAfterOtherDeletes(friendshipService::accept));

        assertConflict(thrown);
    }

    @Test
    @DisplayName("거절하는 사이에 상대가 요청을 취소하면 409-5")
    void t2() {
        Throwable thrown = catchThrowable(() -> changeAfterOtherDeletes(friendshipService::reject));

        assertConflict(thrown);
    }

    @Test
    @DisplayName("삭제하는 사이에 상대가 먼저 삭제하면 409-5")
    void t3() {
        Throwable thrown = catchThrowable(() -> changeAfterOtherDeletes(friendshipService::delete));

        assertConflict(thrown);
    }

    /**
     * 바깥 트랜잭션이 관계를 읽어 둔 뒤, 별도 트랜잭션이 그 행을 지우고 커밋한다. 그다음 바깥 트랜잭션이 읽어 둔 관계를 바꾼다.
     */
    private void changeAfterOtherDeletes(Consumer<Friendship> change) {
        TransactionTemplate outer = new TransactionTemplate(transactionManager);
        TransactionTemplate other = new TransactionTemplate(transactionManager);
        other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        outer.executeWithoutResult(status -> {
            Friendship friendship = friendshipService.findById(friendshipId).get();

            other.executeWithoutResult(otherStatus -> friendshipRepository.deleteById(friendshipId));

            change.accept(friendship);
        });
    }

    private void assertConflict(Throwable thrown) {
        assertThat(thrown).isInstanceOf(ServiceException.class);
        assertThat(((ServiceException) thrown).getRsData().resultCode()).isEqualTo("409-5");
        assertThat(friendshipRepository.findById(friendshipId)).isEmpty();
    }
}
