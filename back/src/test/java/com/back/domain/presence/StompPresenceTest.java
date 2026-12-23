package com.back.domain.presence;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.repository.FriendshipRepository;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.room.PlayTicketService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * STOMP 연결(/ws/stomp)과 친구 접속 상태. 실제 서버를 띄우고 STOMP로 접속한다.
 * 연결을 받는 스레드가 DB에서 친구를 찾으므로 @Transactional로 되돌리지 않고, 만든 친구 관계는 테스트가 끝날 때 지운다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class StompPresenceTest {
    @Value("${local.server.port}")
    int port;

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
                // 서버가 이미 끊은 연결이다 (t6처럼 ERROR를 보낸 뒤 서버가 닫는 경우)
            }
        }
        // 다음 테스트가 남은 연결의 영향을 받지 않게, 모두 오프라인이 될 때까지 기다린다
        waitUntil(() -> !presenceService.isOnline(user1.getId())
                && !presenceService.isOnline(user2.getId())
                && !presenceService.isOnline(user3.getId()));
        friendshipRepository.deleteAllById(createdFriendshipIds);
    }

    @Test
    @DisplayName("입장권이 없거나 모르는 입장권이면 연결할 수 없다")
    void t1() {
        assertThatThrownBy(() -> connect("")).isInstanceOf(ExecutionException.class);
        assertThatThrownBy(() -> connect("nope")).isInstanceOf(ExecutionException.class);
        assertThat(presenceService.isOnline(user1.getId())).isFalse();
    }

    @Test
    @DisplayName("게임 방 입장권(게임이 담긴 것)으로는 연결할 수 없고, 한 번 쓴 입장권으로 다시 연결할 수 없다")
    void t2() throws Exception {
        String gameTicket = playTicketService.issue(user1.getId(), "유저1", 1L, false);
        assertThatThrownBy(() -> connect(gameTicket)).isInstanceOf(ExecutionException.class);

        String ticket = ticketOf(user1);
        connect(ticket);
        assertThatThrownBy(() -> connect(ticket)).isInstanceOf(ExecutionException.class);
    }

    @Test
    @DisplayName("친구가 접속하면 ONLINE, 모든 연결을 닫으면 OFFLINE을 받는다")
    void t3() throws Exception {
        makeFriends(user1, user2);
        Inbox inbox = subscribePresence(user2);

        StompSession friend = connect(ticketOf(user1));
        JsonNode online = inbox.next();
        assertThat(online.path("memberId").asLong()).isEqualTo(user1.getId());
        assertThat(online.path("status").asString()).isEqualTo("ONLINE");
        assertThat(presenceService.isOnline(user1.getId())).isTrue();

        friend.disconnect();
        JsonNode offline = inbox.next();
        assertThat(offline.path("memberId").asLong()).isEqualTo(user1.getId());
        assertThat(offline.path("status").asString()).isEqualTo("OFFLINE");
        assertThat(presenceService.isOnline(user1.getId())).isFalse();
    }

    @Test
    @DisplayName("탭을 두 개 열고 하나만 닫으면 온라인 그대로이고, 둘 다 닫아야 OFFLINE을 받는다")
    void t4() throws Exception {
        makeFriends(user1, user2);
        Inbox inbox = subscribePresence(user2);

        StompSession tab1 = connect(ticketOf(user1));
        StompSession tab2 = connect(ticketOf(user1));
        assertThat(inbox.next().path("status").asString()).isEqualTo("ONLINE");

        tab1.disconnect();
        assertThat(inbox.poll(500)).isNull(); // 아직 탭 하나가 열려 있다
        assertThat(presenceService.isOnline(user1.getId())).isTrue();

        tab2.disconnect();
        assertThat(inbox.next().path("status").asString()).isEqualTo("OFFLINE");
    }

    @Test
    @DisplayName("친구가 아닌 회원의 접속 상태는 받지 않는다")
    void t5() throws Exception {
        Inbox inbox = subscribePresence(user2);

        connect(ticketOf(user3));
        waitUntil(() -> presenceService.isOnline(user3.getId()));

        assertThat(inbox.poll(500)).isNull();
    }

    @Test
    @DisplayName("자기 주소(/user/queue/...)가 아닌 곳은 구독할 수 없다 (남에게 가는 메시지를 엿보지 못한다)")
    void t6() throws Exception {
        CompletableFuture<String> error = new CompletableFuture<>();
        StompSession session = connect(ticketOf(user1), new StompSessionHandlerAdapter() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return byte[].class;
            }

            // 서버가 보낸 ERROR 프레임이 여기로 온다
            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                error.complete(String.valueOf(headers.get("message")));
            }
        });

        session.subscribe("/queue/presence-user" + session.getSessionId(), new Inbox());

        assertThat(error.get(5, TimeUnit.SECONDS)).isNotEmpty();
        assertThat(subscriptionCount(user1)).isZero();
    }

    @Test
    @DisplayName("화면에서 서버로 메시지를 보낼 수 없다 (다른 회원에게 가짜 접속 상태를 보내지 못한다)")
    void t7() throws Exception {
        makeFriends(user1, user2);
        Inbox inbox = subscribePresence(user2);
        // 진짜로는 있을 수 없는 회원 번호. 받은 메시지 중에 이 번호가 있으면 가짜가 전달된 것이다
        byte[] fake = "{\"memberId\":999999,\"status\":\"ONLINE\"}".getBytes();

        for (String destination : List.of("/user/" + user2.getId() + "/queue/presence", "/queue/presence")) {
            CompletableFuture<String> error = new CompletableFuture<>();
            StompSession sender = connect(ticketOf(user1), new StompSessionHandlerAdapter() {
                @Override
                public Type getPayloadType(StompHeaders headers) {
                    return byte[].class;
                }

                // 서버가 보낸 ERROR 프레임이 여기로 온다
                @Override
                public void handleFrame(StompHeaders headers, Object payload) {
                    error.complete(String.valueOf(headers.get("message")));
                }
            });

            sender.send(destination, fake);

            assertThat(error.get(5, TimeUnit.SECONDS)).isNotEmpty();
        }

        // 보낸 뒤 1초 동안 받은 메시지(user1의 ONLINE·OFFLINE)에 가짜가 없어야 한다
        long deadline = System.currentTimeMillis() + 1000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode m = inbox.poll(100);
            if (m != null) assertThat(m.path("memberId").asLong()).isEqualTo(user1.getId());
        }
    }

    // ------------------------------------------------------------------ 도우미

    String ticketOf(Member member) {
        // 게임 없이 받은 입장권 = DM·접속 상태용
        return playTicketService.issue(member.getId(), member.getName(), null, false);
    }

    void makeFriends(Member requester, Member receiver) {
        Friendship friendship = friendshipService.request(requester, receiver.getId());
        // 이 테스트는 트랜잭션 밖이라, 수락은 트랜잭션 안에서 다시 꺼낸 관계로 해야 DB에 저장된다
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                friendshipService.accept(friendshipRepository.findById(friendship.getId()).get()));
        createdFriendshipIds.add(friendship.getId());
    }

    StompSession connect(String ticket) throws Exception {
        return connect(ticket, new StompSessionHandlerAdapter() {
        });
    }

    StompSession connect(String ticket, StompSessionHandlerAdapter handler) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        StompSession session = client.connectAsync("ws://localhost:" + port + "/ws/stomp?ticket=" + ticket, handler)
                .get(5, TimeUnit.SECONDS);
        sessions.add(session);
        return session;
    }

    /** 회원으로 접속해 접속 상태를 구독한다. 서버에 구독이 등록될 때까지 기다린 뒤 돌려준다 */
    Inbox subscribePresence(Member member) throws Exception {
        StompSession session = connect(ticketOf(member));
        Inbox inbox = new Inbox();
        session.subscribe("/user/queue/presence", inbox);
        waitUntil(() -> subscriptionCount(member) == 1);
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
            if (m == null) throw new AssertionError("5초 안에 접속 상태 메시지가 오지 않았습니다");
            return m;
        }

        JsonNode poll(long millis) throws InterruptedException {
            return messages.poll(millis, TimeUnit.MILLISECONDS);
        }
    }
}
