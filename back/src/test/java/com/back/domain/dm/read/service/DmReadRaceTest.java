package com.back.domain.dm.read.service;

import com.back.domain.dm.message.service.DmService;
import com.back.domain.dm.read.dto.DmReadDto;
import com.back.domain.dm.read.entity.DmRead;
import com.back.domain.dm.read.repository.DmReadRepository;
import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 같은 대화를 처음 읽음으로 표시하는 요청 두 개가 겹친 경우.
 * 실제로 겹치게 만들기 어려워서, 줄이 있는지 확인한 직후에 다른 요청이 먼저 줄을 만든 상황을 흉내 낸다.
 * 읽음 표시는 트랜잭션을 직접 열고 실패하면 다시 하므로 @Transactional로 되돌리지 않고, 만든 것은 끝날 때 지운다.
 */
@SpringBootTest
@ActiveProfiles("test")
class DmReadRaceTest {
    @Autowired
    DmReadService dmReadService;
    @Autowired
    DmService dmService;
    @Autowired
    MemberService memberService;
    @Autowired
    FriendshipService friendshipService;
    @Autowired
    FriendshipRepository friendshipRepository;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @MockitoSpyBean
    DmReadRepository dmReadRepository;

    Member user1;
    Member user2;
    final List<Long> createdFriendshipIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        user1 = memberService.findByUsername("user1").get();
        user2 = memberService.findByUsername("user2").get();

        Friendship friendship = friendshipService.request(user1, user2.getId());
        // 이 테스트는 트랜잭션 밖이라, 수락은 트랜잭션 안에서 다시 꺼낸 관계로 해야 DB에 저장된다
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                friendshipService.accept(friendshipRepository.findById(friendship.getId()).get()));
        createdFriendshipIds.add(friendship.getId());
    }

    @AfterEach
    void tearDown() {
        // (자동 커밋이 꺼져 있어, 트랜잭션 안에서 지워야 실제로 지워진다)
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.update("delete from dm_read where member_id in (?, ?)", user1.getId(), user2.getId());
            jdbcTemplate.update("delete from dm_message where sender_id in (?, ?)", user1.getId(), user2.getId());
        });
        friendshipRepository.deleteAllById(createdFriendshipIds);
    }

    @Test
    @DisplayName("처음 읽음 표시가 다른 요청과 겹쳐 저장에 실패하면, 다시 해서 먼저 만들어진 줄을 옮긴다")
    void t1() {
        long first = dmService.send(user2, user1.getId(), "하나").id();
        long last = dmService.send(user2, user1.getId(), "둘").id();

        // "이 대화에 줄이 있나"를 확인한 직후에 다른 요청이 first까지 읽었다는 줄을 만들고 커밋한 상황.
        // 그러면 이 요청의 저장은 실제 유일 제약(uk_dm_read_member_other)에 걸려야 한다.
        // (저장소가 인터페이스라 진짜 메서드를 부를 수 없어서, 조회는 같은 내용을 SQL로 대신한다)
        TransactionTemplate otherRequest = new TransactionTemplate(transactionManager);
        otherRequest.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        AtomicInteger lookups = new AtomicInteger();
        doAnswer(invocation -> {
            Optional<Long> found = jdbcTemplate.queryForList(
                    "select last_read_message_id from dm_read where member_id = ? and other_member_id = ?",
                    Long.class, user1.getId(), user2.getId()
            ).stream().findFirst();

            if (lookups.getAndIncrement() == 0) otherRequest.executeWithoutResult(status -> jdbcTemplate.update(
                    "insert into dm_read (member_id, other_member_id, last_read_message_id) values (?, ?, ?)",
                    user1.getId(), user2.getId(), first
            ));

            return found;
        }).when(dmReadRepository).findLastReadMessageId(user1.getId(), user2.getId());

        DmReadDto result = dmReadService.markRead(user1, user2.getId(), last);

        assertThat(result.lastReadMessageId()).isEqualTo(last);
        assertThat(result.unreadCount()).isZero();
        // 줄은 하나뿐이고, 저장은 한 번만 시도했다 (제약에 걸려 실패했고, 다시 할 때는 있는 줄을 옮겼다)
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from dm_read where member_id = ? and other_member_id = ?",
                Integer.class, user1.getId(), user2.getId()
        )).isEqualTo(1);
        verify(dmReadRepository, times(1)).saveAndFlush(any(DmRead.class));
    }

    @Test
    @DisplayName("겹치지 않으면 저장한 값이 커밋된다")
    void t2() {
        long last = dmService.send(user2, user1.getId(), "하나").id();

        dmReadService.markRead(user1, user2.getId(), last);

        assertThat(jdbcTemplate.queryForObject(
                "select last_read_message_id from dm_read where member_id = ? and other_member_id = ?",
                Long.class, user1.getId(), user2.getId()
        )).isEqualTo(last);
        assertThat(dmReadService.findUnread(user1).total()).isZero();
    }
}
