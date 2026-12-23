package com.back.domain.dm.message.service;

import com.back.domain.dm.message.dto.DmMessageDto;
import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.room.PlayTicketService;
import com.back.domain.presence.PresenceService;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Type;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * DM 실시간 전달. 실제 서버를 띄우고 STOMP(/ws/stomp)로 접속해 /user/queue/dm 으로 받는다.
 * 전달은 저장이 커밋된 뒤에 일어나므로 @Transactional로 되돌리지 않고, 만든 친구 관계와 메시지는 테스트가 끝날 때 지운다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class DmDeliveryTest {
    @Value("${local.server.port}")
    int port;

    @Autowired
    DmService dmService;
    @Autowired
    PlayTicketService playTicketService;
    @Autowired
    MemberService memberService;
    @Autowired
    FriendshipService friendshipService;
    @Autowired
    FriendshipRepository friendshipRepository;
    @Autowired
    PresenceService presenceService;
    @Autowired
    SimpUserRegistry userRegistry;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    JdbcTemplate jdbcTemplate;

    Member user1;
    Member user2;
    Member user3;
    final List<Long> createdFriendshipIds = new ArrayList<>();
    final List<StompSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        user1 = memberService.findByUsername("user1").get();
        user2 = memberService.findByUsername("user2").get();
        user3 = memberService.findByUsername("user3").get();
    }

    @AfterEach
    void tearDown() {
        for (StompSession session : sessions) {
            try {
                if (session.isConnected()) session.disconnect();
            } catch (RuntimeException ignored) {
                // 이미 끊긴 연결이다
            }
        }
        // 다음 테스트가 남은 연결의 영향을 받지 않게, 모두 오프라인이 될 때까지 기다린다
        waitUntil(() -> !presenceService.isOnline(user1.getId())
                && !presenceService.isOnline(user2.getId())
                && !presenceService.isOnline(user3.getId()));
        // 이 테스트가 쓰는 세 회원의 메시지만 지운다 (시드 데이터에는 DM이 없다)
        // (자동 커밋이 꺼져 있어, 트랜잭션 안에서 지워야 실제로 지워진다)
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                jdbcTemplate.update("delete from dm_message where sender_id in (?, ?, ?)",
                        user1.getId(), user2.getId(), user3.getId()));
        friendshipRepository.deleteAllById(createdFriendshipIds);
    }

    @Test
    @DisplayName("받는 사람이 접속해 있으면 보낸 메시지를 바로 받는다. API 응답과 같은 모양이다")
    void t1() throws Exception {
        makeFriends(user1, user2);
        Inbox inbox = subscribeDm(user2);

        DmMessageDto sent = dmService.send(user1, user2.getId(), "지금 들어와!");

        JsonNode received = inbox.next();
        assertThat(received.path("id").asLong()).isEqualTo(sent.id());
        assertThat(received.path("senderId").asLong()).isEqualTo(user1.getId());
        assertThat(received.path("receiverId").asLong()).isEqualTo(user2.getId());
        assertThat(received.path("content").asString()).isEqualTo("지금 들어와!");
        assertThat(OffsetDateTime.parse(received.path("createdAt").asString()).toInstant())
                .isEqualTo(sent.createdAt().toInstant());
    }

    @Test
    @DisplayName("받는 사람의 탭이 여러 개면 모두 받고, 보낸 사람과 다른 친구는 받지 않는다")
    void t2() throws Exception {
        makeFriends(user1, user2);
        makeFriends(user1, user3);

        Inbox tab1 = subscribeDm(user2, 1);
        Inbox tab2 = subscribeDm(user2, 2);
        Inbox senderInbox = subscribeDm(user1);
        Inbox otherInbox = subscribeDm(user3);

        dmService.send(user1, user2.getId(), "둘 다 받아야 해");

        assertThat(tab1.next().path("content").asString()).isEqualTo("둘 다 받아야 해");
        assertThat(tab2.next().path("content").asString()).isEqualTo("둘 다 받아야 해");
        assertThat(senderInbox.poll(500)).isNull();
        assertThat(otherInbox.poll(100)).isNull();
    }

    @Test
    @DisplayName("보낸 순서대로 받는다")
    void t3() throws Exception {
        makeFriends(user1, user2);
        Inbox inbox = subscribeDm(user2);

        for (int i = 1; i <= 10; i++) dmService.send(user1, user2.getId(), "메시지 " + i);

        for (int i = 1; i <= 10; i++)
            assertThat(inbox.next().path("content").asString()).isEqualTo("메시지 " + i);
    }

    @Test
    @DisplayName("받는 사람이 접속해 있지 않아도 보낼 수 있고, 나중에 기록으로 본다")
    void t4() {
        makeFriends(user1, user2);

        DmMessageDto sent = dmService.send(user1, user2.getId(), "나중에 봐");

        assertThat(dmService.findMessages(user2, user1.getId(), null).messages())
                .extracting(DmMessageDto::id).containsExactly(sent.id());
    }

    @Test
    @DisplayName("친구가 아니어서 거절된 메시지는 전달되지 않는다")
    void t5() throws Exception {
        Inbox inbox = subscribeDm(user2);

        assertThatThrownBy(() -> dmService.send(user1, user2.getId(), "안녕"))
                .isInstanceOf(ServiceException.class);

        assertThat(inbox.poll(500)).isNull();
    }

    @Test
    @DisplayName("저장이 롤백되면 전달되지 않는다 — 커밋된 뒤에만 보낸다")
    void t6() throws Exception {
        makeFriends(user1, user2);
        Inbox inbox = subscribeDm(user2);

        // 보내기는 성공했지만 바깥 트랜잭션이 롤백된다. 커밋 전에 전달하면 저장되지 않은 메시지가 화면에 뜬다.
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            dmService.send(user1, user2.getId(), "저장되지 않을 메시지");
            status.setRollbackOnly();
        });

        assertThat(inbox.poll(500)).isNull();
        assertThat(dmService.findMessages(user2, user1.getId(), null).messages()).isEmpty();

        // 같은 연결로 커밋된 메시지는 받는다 (위에서 안 온 것이 연결 문제가 아님을 확인)
        dmService.send(user1, user2.getId(), "저장된 메시지");
        assertThat(inbox.next().path("content").asString()).isEqualTo("저장된 메시지");
    }

    // ------------------------------------------------------------------ 도우미

    void makeFriends(Member requester, Member receiver) {
        Friendship friendship = friendshipService.request(requester, receiver.getId());
        // 이 테스트는 트랜잭션 밖이라, 수락은 트랜잭션 안에서 다시 꺼낸 관계로 해야 DB에 저장된다
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                friendshipService.accept(friendshipRepository.findById(friendship.getId()).get()));
        createdFriendshipIds.add(friendship.getId());
    }

    Inbox subscribeDm(Member member) throws Exception {
        return subscribeDm(member, 1);
    }

    /**
     * 회원으로 접속해 DM을 구독한다. 서버에 구독이 등록될 때까지 기다린 뒤 돌려준다.
     *
     * @param expectedSubscriptions 이 구독까지 포함해 그 회원이 가진 구독 수 (탭을 여러 개 열 때)
     */
    Inbox subscribeDm(Member member, int expectedSubscriptions) throws Exception {
        // 게임 없이 받은 입장권 = DM·접속 상태용
        String ticket = playTicketService.issue(member.getId(), member.getName(), null, false);
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        StompSession session = client.connectAsync(
                "ws://localhost:" + port + "/ws/stomp?ticket=" + ticket, new StompSessionHandlerAdapter() {
                }).get(5, TimeUnit.SECONDS);
        sessions.add(session);

        Inbox inbox = new Inbox();
        session.subscribe("/user/queue/dm", inbox);
        waitUntil(() -> subscriptionCount(member) == expectedSubscriptions);
        return inbox;
    }

    int subscriptionCount(Member member) {
        SimpUser user = userRegistry.getUser(String.valueOf(member.getId()));
        if (user == null) return 0;
        return user.getSessions().stream().mapToInt(s -> s.getSubscriptions().size()).sum();
    }

    static void waitUntil(BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 5000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("5초 안에 조건이 맞지 않았습니다");
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** 받은 메시지를 쌓아 두는 구독 */
    class Inbox implements StompFrameHandler {
        final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            messages.add(mapper.readTree((byte[]) payload));
        }

        JsonNode next() throws InterruptedException {
            JsonNode m = messages.poll(5, TimeUnit.SECONDS);
            if (m == null) throw new AssertionError("5초 안에 DM이 오지 않았습니다");
            return m;
        }

        JsonNode poll(long millis) throws InterruptedException {
            return messages.poll(millis, TimeUnit.MILLISECONDS);
        }
    }
}
