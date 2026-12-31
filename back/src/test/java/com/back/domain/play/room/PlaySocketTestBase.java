package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.scripterror.ScriptErrorService;
import com.back.domain.play.datastore.DataStoreEntry;
import com.back.domain.play.datastore.DataStoreEntryRepository;
import com.back.domain.play.datastore.DataStoreScope;
import com.back.domain.play.datastore.DataStoreService;
import com.back.domain.play.game.event.GameHiddenEvent;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppDeleteService;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.http.HttpGateway;
import com.back.domain.play.playcount.PlayCountService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.domain.shop.purchase.service.PurchaseService;
import com.back.domain.wallet.wallet.service.WalletService;
import com.back.domain.vocabulary.vocabulary.repository.VocabularyRepository;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.repository.WordRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockingDetails;

// 방에 웹소켓으로 접속하는 테스트(PlaySocket…Test)가 함께 쓰는 준비와 정리. 설정이 같아서 서버는 한 번만 띄운다.
// 한 테스트 파일에만 @MockitoBean이나 설정을 더하면 서버를 한 번 더 띄우므로, 필요하면 여기에 넣는다.
// 실제 서버를 띄우고 웹소켓으로 접속한다. 방은 다른 스레드에서 돌고 DB도 커밋돼야 하므로
// @Transactional로 되돌리지 않고, 만든 게임은 테스트가 끝날 때 직접 지운다.
// 스크립트 오류를 모아 저장하는 간격을 줄인다. 기본값 5초면 waitUntil 의 제한 시간과 같다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "custom.play.scriptErrorFlushMillis=100")
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
abstract class PlaySocketTestBase {
    @Value("${local.server.port}")
    int port;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameAppDeleteService gameAppDeleteService;
    @Autowired
    MemberService memberService;
    @Autowired
    RoomManager roomManager;
    @Autowired
    PlayTicketService playTicketService;
    /** 저장소를 연 횟수와 돌려준 횟수를 세려고 진짜 빈을 감싼다 (동작은 그대로) */
    @MockitoSpyBean
    DataStoreService dataStoreService;
    @Autowired
    DataStoreEntryRepository dataStoreEntryRepository;
    @Autowired
    ScriptErrorService scriptErrorService;
    @Autowired
    PlayCountService playCountService;
    @Autowired
    VocabularyService vocabularyService;
    @Autowired
    VocabularyRepository vocabularyRepository;
    @Autowired
    WordRepository wordRepository;
    @Autowired
    ProductService productService;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    EntityManager entityManager;
    @Autowired
    PlatformTransactionManager transactionManager;
    /** 입장하는 사이에 구매가 끝나는 때를 만들려고 감싼다 (동작은 그대로) */
    @MockitoSpyBean
    PurchaseService purchaseService;
    /** 밖으로 나가지 않고 응답을 받으려고 감싼다 (정하지 않은 주소는 그대로) */
    @MockitoSpyBean
    HttpGateway httpGateway;
    @Autowired
    WalletService walletService;
    Member owner;
    /** 구매 테스트에서만 만드는 회원 */
    Member buyer;
    /** 테스트마다 새로 만드는, 발행까지 끝난 게임 */
    long gameId;
    final List<Long> createdGameIds = new ArrayList<>();
    boolean mayLeavePrivateRooms;
    // 여러 스레드가 동시에 접속하는 테스트가 있으므로 동기화된 목록을 쓴다
    final List<WebSocketSession> sessions = Collections.synchronizedList(new ArrayList<>());
    /** 테스트가 바꾼 설정을 되돌리는 일. tearDown 에서 부른다 */
    final List<Runnable> restoreAfterTest = new ArrayList<>();

    @BeforeEach
    void setUp() {
        owner = memberService.findByUsername("user1").get();
        gameId = createGame(true);
    }

    @AfterEach
    void tearDown() {
        restoreAfterTest.forEach(Runnable::run);
        for (WebSocketSession s : sessions) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
        if (mayLeavePrivateRooms) {
            // 빈 비공개 방이 저절로 닫히길 기다리지 않는다. 이렇게 닫으면 방이 목록에서 먼저 빠지므로 저장소를 돌려준 것까지 본다
            for (long id : createdGameIds) roomManager.closeRooms(new GameHiddenEvent(id));
            for (long id : createdGameIds) waitUntil(() -> calls("close", id) == calls("open", id));
        }
        // 방이 모두 닫히고 저장소를 돌려준 뒤에 지워야 남은 저장이 지운 게임에 다시 쓰이지 않는다
        waitUntil(() -> roomManager.roomCount() == 0);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (buyer != null) deleteBuyer();
            for (Long id : createdGameIds) {
                entityManager.createQuery("delete from DataStoreEntry e where e.gameAppId = :id").setParameter("id", id).executeUpdate();
                entityManager.createQuery("delete from Product p where p.gameAppId = :id").setParameter("id", id).executeUpdate();
                entityManager.createQuery("delete from ScriptError e where e.gameAppId = :id").setParameter("id", id).executeUpdate();
                entityManager.createQuery("delete from GamePlay p where p.gameAppId = :id").setParameter("id", id).executeUpdate();
                entityManager.createQuery("delete from GameVersion v where v.gameApp.id = :id").setParameter("id", id).executeUpdate();
                entityManager.createQuery("delete from GameApp g where g.id = :id").setParameter("id", id).executeUpdate();
            }
        });
    }

    /** 구매 기록과 이 구매로 돈이 오간 지갑, 구매자를 지운다. */
    void deleteBuyer() {
        String wallets = "(owner_type = 'PLATFORM' or owner_id in (" + buyer.getId() + ", " + owner.getId() + "))";
        for (String sql : List.of(
                "delete from purchase where buyer_id = " + buyer.getId(),
                "delete from ledger_entry where wallet_id in (select id from wallet where " + wallets + ")",
                "delete from wallet where " + wallets,
                "delete from member where id = " + buyer.getId()
        )) entityManager.createNativeQuery(sql).executeUpdate();
    }

    Set<String> savedKeys(long id) {
        return dataStoreEntryRepository.findByGameAppIdAndScope(id, DataStoreScope.LIVE).stream()
                .map(DataStoreEntry::getKey).collect(Collectors.toSet());
    }

    long publishScript(String script) {
        return publishScript(script, "3d");
    }

    long publishScript(String script, String dimension) {
        Place place = Place.template(dimension);
        place.script = script;
        long id = gameAppService.create(owner, "비공개 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        return id;
    }

    /** 이 테스트의 게임에 대해 DataStoreService의 open/close가 불린 횟수 */
    long calls(String method) {
        return calls(method, gameId);
    }

    long calls(String method, long gameId) {
        return mockingDetails(dataStoreService).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals(method))
                .filter(i -> Long.valueOf(gameId).equals(i.getArguments()[0]))
                .count();
    }

    /** 채팅을 보내고, last 종류의 메시지가 올 때까지 받은 메시지의 종류 */
    List<String> typesBefore(String last, Client client) throws Exception {
        client.chat("안녕");
        List<String> types = new ArrayList<>();
        while (true) {
            JsonNode m = client.messages.poll(5, TimeUnit.SECONDS);
            assertThat(m).as(last + " 메시지가 와야 한다").isNotNull();
            if (m.path("t").asString().equals(last)) return types;
            types.add(m.path("t").asString());
        }
    }

    /** 비공개 방이 빈 채로 버티는 시간을 바꾼다. 테스트가 끝나면 원래대로 돌린다 */
    void privateRoomGrace(long millis) {
        long before = roomManager.privateRoomEmptyGraceMs;
        roomManager.privateRoomEmptyGraceMs = millis;
        restoreAfterTest.add(() -> roomManager.privateRoomEmptyGraceMs = before);
        mayLeavePrivateRooms = true;
    }

    /** 이 테스트의 게임 방 인원 상한을 바꾼다. 아직 바꾸는 API가 없어 DB를 직접 고친다 */
    void setMaxPlayers(int maxPlayers) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                entityManager.createQuery("update GameApp g set g.maxPlayers = :max where g.id = :id")
                        .setParameter("max", maxPlayers)
                        .setParameter("id", gameId)
                        .executeUpdate());
    }

    /** 게임 주인(user1)으로 그 게임의 공개 방에 들어간다. 닉네임은 입장권에 담는다 */
    Client join(long gameId, String nickname) throws Exception {
        return join(gameId, false, owner, nickname);
    }

    /** 로그인한 회원이 받은 것처럼 입장권을 발급하고, 그 입장권으로 접속한다. 권한 확인은 발급 API 테스트에서 본다 */
    Client join(long gameId, boolean draft, Member member, String nickname) throws Exception {
        return connect("/ws/play?ticket=" + playTicketService.issue(member.getId(), nickname, gameId, draft));
    }

    long createGame(boolean publish) {
        long id = gameAppService.create(owner, "방 테스트", "", Place.template("3d")).getId();
        createdGameIds.add(id);
        if (publish) gameAppService.publish(owner, id);
        return id;
    }

    Client connect(String path) throws Exception {
        Client client = new Client();
        client.session = new StandardWebSocketClient()
                .execute(client, "ws://localhost:" + port + path)
                .get(5, TimeUnit.SECONDS);
        sessions.add(client.session);
        return client;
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

    /** 받은 메시지를 쌓아 두고, 원하는 종류(t)가 올 때까지 기다려 꺼내는 테스트용 접속 */
    class Client extends TextWebSocketHandler {
        WebSocketSession session;
        final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
        /** 꺼내 간 것까지 지금까지 받은 메시지 전부 */
        final List<String> received = Collections.synchronizedList(new ArrayList<>());
        final CompletableFuture<CloseStatus> closeStatus = new CompletableFuture<>();

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            received.add(message.getPayload());
            messages.add(mapper.readTree(message.getPayload()));
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closeStatus.complete(status);
        }

        /** 방은 초당 20번 상태를 보내므로, 다른 종류는 건너뛰고 원하는 종류만 기다린다. */
        JsonNode next(String type) throws InterruptedException {
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                JsonNode m = messages.poll(100, TimeUnit.MILLISECONDS);
                if (m != null && type.equals(m.path("t").asString())) return m;
            }
            throw new AssertionError("5초 안에 '" + type + "' 메시지가 오지 않았습니다");
        }

        /** 이 값이 담긴 다음 tick */
        JsonNode nextTickWith(String field) throws InterruptedException {
            for (int i = 0; i < 100; i++) {
                JsonNode tick = next("tick");
                if (tick.has(field)) return tick;
            }
            throw new AssertionError("'" + field + "'이 담긴 tick이 오지 않았습니다");
        }

        /** 키 설명이 담긴 다음 tick */
        JsonNode nextKeyLabels() throws InterruptedException {
            return nextTickWith("keyLabels");
        }

        /** 채팅을 보낸다. 방의 도배 방지(최소 간격)에 걸리지 않게 조금 쉬었다 보낸다. */
        void chat(String text) throws Exception {
            Thread.sleep(400);
            send(Map.of("t", "chat", "text", text));
        }

        /** 키를 누른다. 앞 스크립트가 느린 CI에서 오래 걸렸어도 방이 다 쉰 뒤가 되게 넉넉히 기다린다. 한꺼번에 도착한 입력은 InputRestTest 에서 본다 */
        void pressAfterRest(String key) throws Exception {
            Thread.sleep(500);
            send(Map.of("t", "key", "key", key));
        }

        void send(Map<String, ?> message) throws Exception {
            session.sendMessage(new TextMessage(mapper.writeValueAsString(message)));
        }

        /** tick에 담긴 그 플레이어의 정보가 조건에 맞을 때까지 기다린다 */
        JsonNode nextPlayer(String id, Predicate<JsonNode> condition) throws InterruptedException {
            for (int i = 0; i < 100; i++) {
                for (JsonNode player : next("tick").path("players"))
                    if (player.path("id").asString().equals(id) && condition.test(player)) return player;
            }
            throw new AssertionError("조건에 맞는 tick이 오지 않았습니다");
        }

        /** 다음 알림의 글자 */
        String nextText() throws InterruptedException {
            return next("msg").path("text").asString();
        }

        CloseStatus closed() throws Exception {
            return closeStatus.get(5, TimeUnit.SECONDS);
        }
    }
}
