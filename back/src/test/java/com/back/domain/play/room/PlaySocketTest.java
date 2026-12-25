package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.scripterror.ScriptErrorService;
import com.back.domain.play.datastore.DataStoreEntry;
import com.back.domain.play.datastore.DataStoreEntryRepository;
import com.back.domain.play.datastore.DataStoreScope;
import com.back.domain.play.datastore.DataStoreService;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppDeleteService;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.http.HttpGateway;
import com.back.domain.play.playcount.PlayCount;
import com.back.domain.play.playcount.PlayCountService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.domain.shop.purchase.service.PurchaseService;
import com.back.domain.wallet.wallet.service.WalletService;
import com.back.domain.vocabulary.vocabulary.repository.VocabularyRepository;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

// 실제 서버를 띄우고 웹소켓으로 접속한다. 방은 다른 스레드에서 돌고 DB도 커밋돼야 하므로
// @Transactional로 되돌리지 않고, 만든 게임은 테스트가 끝날 때 직접 지운다.
// 스크립트 오류를 모아 저장하는 간격을 줄인다. 기본값 5초면 waitUntil 의 제한 시간과 같다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "custom.play.scriptErrorFlushMillis=100")
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class PlaySocketTest {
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
    // t9에서 여러 스레드가 동시에 접속하므로 동기화된 목록을 쓴다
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

    @Test
    @DisplayName("발행된 게임에 접속하면 방에 들어가 init 메시지로 게임 정보와 맵을 받는다")
    void t1() throws Exception {
        Client client = join(gameId, "하준");

        JsonNode init = client.next("init");
        assertThat(init.path("title").asString()).isEqualTo("방 테스트");
        assertThat(init.path("draft").asBoolean()).isFalse();
        assertThat(init.path("parts").size()).isEqualTo(2); // 템플릿 맵: 바닥판 + 스폰 지점
        assertThat(init.path("players").size()).isEqualTo(1);
        assertThat(init.path("players").get(0).path("name").asString()).isEqualTo("하준");
        assertThat(roomManager.playerCount(gameId)).isEqualTo(1);
    }

    @Test
    @DisplayName("서버 스크립트가 실행된다: 템플릿 스크립트가 들어온 사람에게 인사 메시지를 보낸다")
    void t2() throws Exception {
        Client client = join(gameId, "하준");

        JsonNode msg = client.next("msg");
        assertThat(msg.path("text").asString()).isEqualTo("어서 오세요, 하준님!");
    }

    @Test
    @DisplayName("같은 게임에 두 명이 들어오면 같은 방에서 서로를 보고, 모두 나가면 방이 닫힌다")
    void t3() throws Exception {
        Client a = join(gameId, "하준");
        a.next("init");
        Client b = join(gameId, "민재");
        JsonNode initB = b.next("init");

        assertThat(initB.path("players").size()).isEqualTo(2);
        assertThat(a.next("join").path("player").path("name").asString()).isEqualTo("민재");
        assertThat(roomManager.roomCount()).isEqualTo(1);
        assertThat(roomManager.playerCount(gameId)).isEqualTo(2);

        a.session.close();
        b.session.close();
        waitUntil(() -> roomManager.roomCount() == 0);
        assertThat(roomManager.playerCount(gameId)).isZero();
    }

    @Test
    @DisplayName("다시 발행하면 다음 입장부터 새 버전 방이 열리고, 옛 버전 방은 그대로 남는다")
    void t4() throws Exception {
        Client a = join(gameId, "하준");
        a.next("init");

        gameAppService.publish(owner, gameId);
        Client b = join(gameId, "민재");
        JsonNode initB = b.next("init");

        assertThat(initB.path("players").size()).isEqualTo(1); // 하준은 옛 버전 방에 있다
        assertThat(roomManager.roomCount()).isEqualTo(2);
        assertThat(roomManager.playerCount(gameId)).isEqualTo(2);
    }

    @Test
    @DisplayName("맵의 배경색을 들어올 때 알려 준다. 고르지 않은 맵은 하늘색이다")
    void skyColor() throws Exception {
        assertThat(join(gameId, "하준").next("init").path("skyColor").asString()).isEqualTo("#bfe3ff");

        Place place = Place.template("3d");
        place.skyColor = "#101030";
        long id = gameAppService.create(owner, "밤", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        assertThat(join(id, "하준").next("init").path("skyColor").asString()).isEqualTo("#101030");
    }

    @Test
    @DisplayName("발행 전 게임이나 없는 게임에 접속하면 연결이 닫힌다")
    void t5() throws Exception {
        long draftOnly = createGame(false);

        // 발급할 때 확인하지만, 30초 사이에 비공개 처리될 수도 있어 들어올 때도 다시 확인한다
        assertThat(join(draftOnly, "하준").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);
        assertThat(join(999999, "하준").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);
        assertThat(roomManager.roomCount()).isZero();
    }

    @Test
    @DisplayName("테스트 플레이(초안) 입장권이면 초안 맵과 초안 저장소로 방이 열리고, 공개 방과 따로다")
    void t6() throws Exception {
        Client live = join(gameId, "서연");
        Client a = join(gameId, true, owner, "하준");

        live.next("init");
        JsonNode init = a.next("init");
        assertThat(init.path("draft").asBoolean()).isTrue();
        assertThat(init.path("players").size()).isEqualTo(1); // 공개 방의 서연은 보이지 않는다
        assertThat(roomManager.roomCount()).isEqualTo(2);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1); // 초안 방은 공개 방으로 세지 않는다
        assertThat(roomManager.playerCount(gameId)).isEqualTo(1);
        assertThat(scopeCalls("open", DataStoreScope.DRAFT)).isEqualTo(1);

        a.session.close();
        waitUntil(() -> roomManager.roomCount() == 1);
        waitUntil(() -> scopeCalls("close", DataStoreScope.DRAFT) == 1); // 초안 저장소를 돌려준다
        assertThat(scopeCalls("close", DataStoreScope.LIVE)).isZero(); // 공개 방이 쓰는 저장소는 그대로다
    }

    @Test
    @DisplayName("테스트 플레이 중인 게임은 삭제할 수 없고, 창을 닫으면 방이 남긴 저장값까지 지워진다")
    void t42() throws Exception {
        Place place = Place.template("3d");
        place.script = "players.onLeave((p) => datastore.set('나감', 1));";
        long id = gameAppService.create(owner, "지울 게임", "", place).getId();
        createdGameIds.add(id);
        Client a = join(id, true, owner, "하준");
        a.next("init");

        assertThatThrownBy(() -> gameAppDeleteService.delete(owner, id)).hasMessageContaining("409-8");

        a.session.close();
        waitUntil(() -> dataStoreEntryRepository.findByGameAppIdAndScope(id, DataStoreScope.DRAFT).size() == 1);
        waitUntil(() -> { // 값이 저장된 뒤에도 방이 닫히는 중이면 잠깐 거절될 수 있다
            try {
                gameAppDeleteService.delete(owner, id);
                return true;
            } catch (ServiceException e) {
                return false;
            }
        });

        assertThat(dataStoreEntryRepository.findByGameAppIdAndScope(id, DataStoreScope.DRAFT)).isEmpty();
        assertThat(join(id, true, owner, "하준").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);
    }

    @Test
    @DisplayName("테스트 플레이 방을 준비하는 사이 게임이 지워지면 방을 열지 않고 저장소를 돌려준다")
    void t43() throws Exception {
        long id = createGame(false);
        doAnswer(invocation -> {
            gameAppDeleteService.delete(owner, id); // 맵까지 읽은 뒤, 저장소를 열기 직전에 지워진다
            return invocation.callRealMethod();
        }).when(dataStoreService).open(id, DataStoreScope.DRAFT);

        assertThat(join(id, true, owner, "하준").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);
        assertThat(roomManager.roomCount()).isZero();
        assertThat(calls("open", id)).isEqualTo(1);
        assertThat(calls("close", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("게임을 지우는 도중에 온 발행 요청은 기다렸다가, 지워진 뒤 없는 게임으로 끝난다")
    void t44() {
        long id = createGame(false);

        CompletableFuture<Void> publish = new TransactionTemplate(transactionManager).execute(status -> {
            gameAppDeleteService.delete(owner, id); // 아직 커밋되지 않았다
            CompletableFuture<Void> request = CompletableFuture.runAsync(() -> gameAppService.publish(owner, id));
            assertThatThrownBy(() -> request.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            return request;
        });

        assertThatThrownBy(() -> publish.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> gameAppService.findDraft(owner, id)).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("입장권이 없거나 모르는 입장권이면 연결이 닫힌다")
    void t7() throws Exception {
        assertThat(connect("/ws/play").closed()).isEqualTo(PlaySocketHandler.TICKET_INVALID);
        assertThat(connect("/ws/play?ticket=nope").closed()).isEqualTo(PlaySocketHandler.TICKET_INVALID);
        assertThat(connect("/ws/play?game=" + gameId + "&name=하준").closed()).isEqualTo(PlaySocketHandler.TICKET_INVALID);
    }

    @Test
    @DisplayName("이름의 제어 문자와 꺾쇠는 지우고 16자로 자르며, 비어 있으면 임시 이름을 준다")
    void t8() {
        assertThat(PlaySocketHandler.cleanName("<b>하준</b>")).isEqualTo("b하준/b");
        assertThat(PlaySocketHandler.cleanName("가".repeat(20))).hasSize(16);
        assertThat(PlaySocketHandler.cleanName("  ")).startsWith("Player");
        assertThat(PlaySocketHandler.cleanName(null)).startsWith("Player");
        assertThat(PlaySocketHandler.cleanName("%zz")).isEqualTo("%zz"); // 닉네임은 주소가 아니라 입장권에서 오므로 디코딩하지 않는다
    }

    @Test
    @DisplayName("단어장 저장을 반복문으로 불러도 정해진 수까지만 기다리고, 결과가 온 뒤에는 다시 저장할 수 있다")
    void t28() throws Exception {
        Place place = Place.template("3d");
        place.script = """
                players.onJoin(async (p) => {
                  const saves = [];
                  for (let i = 0; i < 1000; i++) saves.push(p.saveToVocabulary('사과'));
                  const over = (await Promise.all(saves)).filter((r) => String(r.reason).includes('동시에')).length;
                  const again = await p.saveToVocabulary('사과');
                  p.message(over + ' / ' + String(again.reason).includes('동시에'));
                });
                """;
        long id = gameAppService.create(owner, "단어장 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        // 회원이라 실제로 저장되므로, 다른 테스트와 겹치지 않는 회원으로 들어가고 끝나면 지운다
        Member member = memberService.findByUsername("user3").get();
        Set<Long> wordIdsBefore = wordRepository.findAll().stream().map(Word::getId).collect(Collectors.toSet());
        Set<Long> vocabularyIdsBefore = vocabularyRepository.findAll().stream().map(v -> v.getId()).collect(Collectors.toSet());
        try {
            // 결과가 온 뒤의 저장은 동시 저장 한도에 걸리지 않는다
            assertThat(join(id, false, member, "하준").next("msg").path("text").asString())
                    .isEqualTo((1000 - ScriptRequests.MAX_PENDING_SAVES) + " / false");
        } finally {
            vocabularyRepository.deleteAll(vocabularyRepository.findAll().stream().filter(v -> !vocabularyIdsBefore.contains(v.getId())).toList());
            wordRepository.deleteAll(wordRepository.findAll().stream().filter(w -> !wordIdsBefore.contains(w.getId())).toList());
        }
    }

    @Test
    @DisplayName("외부 요청은 옵션 그대로 나가고 응답과 오류가 스크립트로 돌아온다. 한꺼번에 많이 보내도 정해진 수까지만 나가며, 끝난 뒤에는 다시 보낼 수 있다")
    void t110() throws Exception {
        List<String> sentOptions = Collections.synchronizedList(new ArrayList<>());
        doAnswer(call -> {
            sentOptions.add(call.getArgument(2));
            Consumer<HttpGateway.Result> done = call.getArgument(3);
            // 진짜 관문처럼 방의 loop 가 아닌 스레드에서 결과를 준다
            Thread.ofVirtual().start(() -> done.accept(new HttpGateway.Result(null, """
                    {"status": 201, "headers": {"content-type": "application/json"}, "text": "{\\"n\\": 7}"}""")));
            return null;
        }).when(httpGateway).fetch(any(), eq("https://ok.example.com"), any(), any());
        Place place = Place.template("3d");
        place.script = """
                players.onJoin(async (p) => {
                  const ok = await http.fetch('https://ok.example.com', { method: 'POST', headers: { 'X-Test': '1' }, body: { word: '사과' } });
                  p.message([ok.status, ok.headers['content-type'], ok.json().n].join(' '));
                  await http.fetch('https://blocked.example.com').catch((e) => p.message(e.message));
                  const all = await Promise.allSettled(Array.from({ length: 100 }, () => http.fetch('https://ok.example.com')));
                  const over = all.filter((r) => String(r.reason).includes('동시에')).length;
                  const again = await http.fetch('https://ok.example.com');
                  p.message(over + ' ' + again.ok);
                });
                """;
        long id = gameAppService.create(owner, "외부 요청 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        Client client = join(id, "하준");
        assertThat(client.next("msg").path("text").asString()).isEqualTo("201 application/json 7");
        assertThat(client.next("msg").path("text").asString()).startsWith("허용되지 않은 도메인입니다: blocked.example.com");
        // 한꺼번에 보낸 100개 중 10개(한 방이 동시에 보낼 수 있는 수)만 나가고 90개는 거절된다
        assertThat(client.next("msg").path("text").asString()).isEqualTo("90 true");
        assertThat(sentOptions).hasSize(1 + 10 + 1);
        assertThat(sentOptions.getFirst()).isEqualTo("""
                {"method":"POST","headers":{"X-Test":"1"},"body":{"word":"사과"}}""");
    }

    @Test
    @DisplayName("회원이 나갈 때 스크립트가 단어장에 저장할 수 있다. 마지막 사람이 나가 방이 닫혀도 이미 부른 저장은 끝까지 된다")
    void t29() throws Exception {
        Member member = memberService.findByUsername("user2").get();
        Set<Long> wordIdsBefore = wordRepository.findAll().stream().map(Word::getId).collect(Collectors.toSet());
        Place place = Place.template("3d");
        place.script = """
                players.onLeave(async (p) => {
                  if (players.all().length > 1) { // 나가는 사람도 아직 들어 있다. 남은 사람이 있으면 하나씩 기다려도 된다
                    await p.saveToVocabulary('사과');
                    await p.saveToVocabulary('과자');
                  } else {
                    for (const word of ['거미', '미소']) p.saveToVocabulary(word);
                  }
                });
                """;
        long id = gameAppService.create(owner, "단어장 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        try {
            // 입장권에 담긴 회원 번호로 들어오므로, 따로 회원 번호를 넣지 않아도 단어장에 저장된다
            Client a = join(id, false, member, "하준");
            a.next("init");
            Client b = join(id, false, member, "민재");
            b.next("init");

            a.session.close();
            waitUntil(() -> savedWords(member).equals(Set.of("사과", "과자")));
            b.session.close();
            waitUntil(() -> savedWords(member).equals(Set.of("사과", "과자", "거미", "미소")));
        } finally {
            vocabularyRepository.deleteAll(vocabularyService.findPage(member.getId(), null, null, 1, 100).getContent());
            wordRepository.deleteAll(wordRepository.findAll().stream().filter(w -> !wordIdsBefore.contains(w.getId())).toList());
        }
    }

    Set<String> savedWords(Member member) {
        return vocabularyService.findPage(member.getId(), null, null, 1, 100).getContent().stream()
                .map(v -> v.getWord().getName()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("스크립트의 market은 그 게임에 등록된 상품만 안다")
    void t30() throws Exception {
        Place place = Place.template("3d");
        place.script = """
                players.onJoin((p) => {
                  p.message([market.hasProduct('CHECKPOINT'), market.hasProduct('OTHER')].join());
                  try { market.prompt(p, 'OTHER'); } catch (e) { p.message(e.message); }
                });
                """;
        long id = gameAppService.create(owner, "상품 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        productService.registerGameProduct(owner, id, "CHECKPOINT", "체크포인트 이용권", 50);
        productService.registerGameProduct(owner, gameId, "OTHER", "다른 게임의 상품", 50);

        Client a = join(id, "하준");
        assertThat(a.next("msg").path("text").asString()).isEqualTo("true,false");
        assertThat(a.next("msg").path("text").asString()).isEqualTo("이 게임에 등록되지 않은 상품입니다: OTHER");
    }

    @Test
    @DisplayName("구매 창은 요청한 플레이어 화면에만 하나씩 뜨고, 사면 그 회원의 모든 접속에 알리며, 다시 들어와도 가지고 있다")
    void purchase() throws Exception {
        Product product = createProductRoom("""
                players.onJoin((p) => p.message('보유 ' + p.owns('CHECKPOINT')));
                players.onChat((p) => p.message(market.prompt(p, 'CHECKPOINT').reason || '창 띄움'));
                players.onPurchase((p, code) => p.message('구매 ' + code + ' ' + p.owns(code)));
                """);
        long id = product.getGameAppId();
        Client a = join(id, false, buyer, "하준");
        Client b = join(id, false, buyer, "하준 탭2");
        Client other = join(id, "민재");
        for (Client client : List.of(a, b, other)) assertThat(client.nextText()).isEqualTo("보유 false");

        a.chat("살래");
        JsonNode offer = a.next("purchase");
        assertThat(offer.path("buyerId").asLong()).isEqualTo(buyer.getId());
        assertThat(offer.path("productId").asLong()).isEqualTo(product.getId());
        assertThat(offer.path("name").asString()).isEqualTo("체크포인트 이용권");
        assertThat(offer.path("price").asLong()).isEqualTo(50);
        assertThat(a.nextText()).isEqualTo("창 띄움");
        assertThat(b.messages).noneMatch(m -> m.path("t").asString().equals("purchase"));

        a.chat("또");
        assertThat(a.nextText()).isEqualTo("구매 창이 이미 열려 있습니다");
        a.send(Map.of("t", "purchaseClosed"));
        a.chat("바로 또");
        assertThat(a.nextText()).isEqualTo("잠시 뒤에 다시 시도해 주세요");
        Thread.sleep(Room.PURCHASE_GAP_MS);
        a.chat("다시");
        a.next("purchase");
        assertThat(a.nextText()).isEqualTo("창 띄움");

        purchaseService.purchase(buyer, product.getId(), "key");
        purchaseService.purchase(buyer, product.getId(), "key"); // 재전송은 다시 알리지 않는다
        assertThat(a.nextText()).isEqualTo("구매 CHECKPOINT true");
        assertThat(b.nextText()).isEqualTo("구매 CHECKPOINT true");
        a.chat("산 뒤");
        assertThat(a.nextText()).isEqualTo("이미 가진 상품입니다");
        assertThat(other.messages).noneMatch(m -> m.path("text").asString().startsWith("구매"));

        assertThat(join(id, false, buyer, "하준").nextText()).isEqualTo("보유 true");
    }

    @Test
    @DisplayName("가진 상품을 읽은 뒤 방에 들어가기 전에 끝난 구매도 들어가자마자 알린다")
    void purchaseWhileJoining() throws Exception {
        Product product = createProductRoom("""
                players.onJoin((p) => p.message('보유 ' + p.owns('CHECKPOINT')));
                players.onPurchase((p, code) => p.message('구매 ' + code));
                """);
        doAnswer(invocation -> {
            Object owned = invocation.callRealMethod();
            // 조회의 읽기 전용 트랜잭션에 끼지 않고 따로 커밋되게 다른 스레드에서 산다
            if (((Set<?>) owned).isEmpty())
                CompletableFuture.runAsync(() -> purchaseService.purchase(buyer, product.getId(), "key")).join();
            return owned;
        }).when(purchaseService).findOwnedProductCodes(buyer.getId(), product.getGameAppId());

        Client client = join(product.getGameAppId(), false, buyer, "하준");

        assertThat(client.nextText()).isEqualTo("보유 false");
        assertThat(client.nextText()).isEqualTo("구매 CHECKPOINT");
    }

    @Test
    @DisplayName("비공개 방에서도 상품이 보이고, 사면 알린다")
    void purchaseInPrivateRoom() throws Exception {
        Product product = createProductRoom("""
                players.onJoin((p) => p.message('상품 ' + market.hasProduct('CHECKPOINT')));
                players.onPurchase((p, code) => p.message('구매 ' + code));
                """);
        long id = product.getGameAppId();
        privateRoomGrace(300);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(id, owner.getId());
        Client client = connect("/ws/play?ticket=" + playTicketService.issue(buyer.getId(), "하준", id, false, room.roomId(), true));
        assertThat(client.nextText()).isEqualTo("상품 true");

        purchaseService.purchase(buyer, product.getId(), "key");
        assertThat(client.nextText()).isEqualTo("구매 CHECKPOINT");
    }

    /** 50코인 이용권을 파는 게임을 발행하고, 100코인을 가진 구매자(buyer)를 만든다 */
    Product createProductRoom(String script) {
        Place place = Place.template("3d");
        place.script = script;
        long id = gameAppService.create(owner, "상품 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        buyer = memberService.join("buyer" + System.nanoTime(), "1234", "구매자");
        walletService.grant(memberService.findByUsername("admin").get(), buyer, 100, "지급");
        return productService.registerGameProduct(owner, id, "CHECKPOINT", "체크포인트 이용권", 50);
    }

    @Test
    @DisplayName("방이 열린 뒤에 등록한 상품은 그 방에서는 보이지 않고, 다시 발행하면 다음 입장부터 보인다")
    void productRegisteredAfterRoomOpened() throws Exception {
        Place place = Place.template("3d");
        place.script = "players.onJoin((p) => p.message(String(market.hasProduct('CHECKPOINT'))));";
        long id = gameAppService.create(owner, "상품 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        assertThat(join(id, "하준").next("msg").path("text").asString()).isEqualTo("false");
        productService.registerGameProduct(owner, id, "CHECKPOINT", "체크포인트 이용권", 50);
        assertThat(join(id, "민재").next("msg").path("text").asString()).isEqualTo("false"); // 하준이 있는 방에 들어간다

        gameAppService.publish(owner, id);
        assertThat(join(id, "서연").next("msg").path("text").asString()).isEqualTo("true");
    }

    @Test
    @DisplayName("여러 명이 동시에 들어왔다 모두 나가면, 저장소를 연 횟수만큼 돌려준다 (열린 저장소가 남지 않는다)")
    void t9() throws Exception {
        List<CompletableFuture<Client>> joins = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            int n = i;
            joins.add(CompletableFuture.supplyAsync(() -> {
                try {
                    return join(gameId, "p" + n);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        for (CompletableFuture<Client> join : joins) join.get(5, TimeUnit.SECONDS).next("init");

        assertThat(roomManager.roomCount()).isEqualTo(1);
        assertThat(roomManager.playerCount(gameId)).isEqualTo(5);

        for (CompletableFuture<Client> join : joins) join.get().session.close();
        waitUntil(() -> roomManager.roomCount() == 0);
        waitUntil(() -> calls("close") == calls("open"));
        assertThat(calls("open")).isPositive();
    }

    @Test
    @DisplayName("다시 발행해 옛 버전 방이 닫혀도, 새 버전 방이 쓰는 저장소는 계속 열려 있다")
    void t10() throws Exception {
        Client a = join(gameId, "하준");
        a.next("init");
        gameAppService.publish(owner, gameId);
        Client b = join(gameId, "민재");
        b.next("init");

        a.session.close();
        waitUntil(() -> roomManager.roomCount() == 1);
        waitUntil(() -> calls("close") == 1);
        assertThat(calls("open")).isEqualTo(2);

        b.session.close();
        waitUntil(() -> calls("close") == 2);
    }

    @Test
    @DisplayName("메모리를 너무 많이 쓴 스크립트만 멈추고, 방에 있는 사람들의 채팅은 계속된다")
    void t11() throws Exception {
        Place place = Place.template("3d");
        place.script = """
                players.onChat((p, text) => {
                  if (text === '쌓기') { const a = []; while (true) a.push('x'.repeat(100000) + a.length); }
                  p.message('스크립트 응답 ' + text);
                });
                """;
        long id = gameAppService.create(owner, "메모리 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        Client a = join(id, true, owner, "하준"); // 스크립트 오류는 테스트 플레이 방에만 온다
        a.next("init");
        Client b = join(id, true, owner, "민재");
        assertThat(b.next("init").path("scriptStopped").asBoolean()).isFalse();

        a.chat("하나");
        assertThat(a.next("msg").path("text").asString()).isEqualTo("스크립트 응답 하나");
        a.chat("쌓기");
        assertThat(a.next("log").path("text").asString()).contains("메모리를 너무 많이");

        for (String text : List.of("하나", "쌓기")) assertThat(b.next("chat").path("text").asString()).isEqualTo(text);

        // 스크립트가 멈춘 뒤에도 채팅은 모두에게 가고, 스크립트는 더 답하지 않는다
        a.chat("둘");
        a.chat("셋");
        for (String text : List.of("둘", "셋")) {
            assertThat(b.next("chat").path("text").asString()).isEqualTo(text);
        }
        waitUntil(() -> a.messages.stream().anyMatch(m -> m.path("text").asString("").equals("셋")));
        assertThat(a.messages).noneMatch(m -> m.path("t").asString().equals("msg"));
        assertThat(a.closeStatus).isNotDone();
        assertThat(b.closeStatus).isNotDone();
    }

    @Test
    @DisplayName("순위표 값은 50자까지만 보내고, 너무 오래 도는 스크립트만 멈춘 뒤 방은 계속된다")
    void t12() throws Exception {
        Place place = Place.template("3d");
        place.script = """
                players.onJoin((p) => { p.setStat('긴값', '가'.repeat(100000)); p.setStat('점수', 7); });
                players.onChat(() => { /^(a+)+\\1b$/.test('a'.repeat(40)); });
                """;
        long id = gameAppService.create(owner, "시간 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        Client a = join(id, true, owner, "하준"); // 스크립트 오류는 테스트 플레이 방에만 온다

        JsonNode stats = a.next("stats").path("rows").get(0).path("stats");
        assertThat(stats.path("긴값").asString()).isEqualTo("가".repeat(50));
        assertThat(stats.path("점수").asInt()).isEqualTo(7);

        a.chat("하나");
        assertThat(a.next("chat").path("text").asString()).isEqualTo("하나");
        waitUntil(() -> a.messages.stream().anyMatch(m -> m.path("text").asString("").contains("너무 오래")));
        a.messages.clear();
        a.next("tick");
        a.chat("둘");
        assertThat(a.next("chat").path("text").asString()).isEqualTo("둘");
    }

    @Test
    @DisplayName("비공개로 바꾸면 열린 방이 닫혀 모두 나가고, 스크립트가 나갈 때 저장한 값은 남고, 새로 들어올 수 없다")
    void t18() throws Exception {
        long id = publishScript("players.onLeave((p) => datastore.set('나감:' + p.name, 1));");
        Client a = join(id, "하준");
        Client b = join(id, "민재");
        Client other = join(gameId, "서연");
        a.next("init");
        b.next("init");
        other.next("init");

        gameAppService.hide(id);

        assertThat(a.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        assertThat(b.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        assertThat(roomManager.playerCount(id)).isZero();
        waitUntil(() -> savedKeys(id).equals(Set.of("나감:하준", "나감:민재")));
        assertThat(join(id, "하준").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);

        other.messages.clear();
        other.next("tick"); // 다른 게임의 방은 그대로 돈다

        gameAppService.unhide(id);
        join(id, "하준").next("init");
    }

    @Test
    @DisplayName("제작자가 공개를 내려도 열린 방이 닫히고 나갈 때 저장한 값이 남는다. 미리 받은 입장권으로도 못 들어오고, 다시 공개하면 들어온다")
    void unpublishClosesRooms() throws Exception {
        long id = publishScript("players.onLeave((p) => datastore.set('나감:' + p.name, 1));");
        Client a = join(id, "하준");
        a.next("init");

        gameAppService.unpublish(owner, id);

        assertThat(a.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        waitUntil(() -> savedKeys(id).equals(Set.of("나감:하준")));
        assertThat(join(id, "하준").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);

        gameAppService.republish(owner, id);
        join(id, "하준").next("init");
    }

    @Test
    @DisplayName("스크립트가 방을 붙잡고 있어도 비공개로 바꾸면 바로 모두 나가고 방이 정리된다")
    void t19() throws Exception {
        long id = publishScript("players.onChat(() => { /^(a+)+\\1b$/.test('a'.repeat(40)); });");
        Client a = join(id, "하준");
        a.next("init");
        a.chat("하나");
        a.next("chat"); // 이 다음부터 스크립트가 방을 붙잡는다

        long start = System.nanoTime();
        gameAppService.hide(id);

        assertThat(a.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        assertThat(System.nanoTime() - start).isLessThan(1_500_000_000L); // 스크립트의 2초 제한을 기다리지 않는다
        waitUntil(() -> calls("close", id) == 1);
    }

    @Test
    @DisplayName("방을 여는 사이에 비공개로 바뀌면 방을 열지 않는다")
    void t20() throws Exception {
        doAnswer(open -> {
            gameAppService.hide(gameId);
            return open.callRealMethod();
        }).when(dataStoreService).open(eq(gameId), any());

        Client a = join(gameId, "하준");

        assertThat(a.closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);
        assertThat(roomManager.roomCount()).isZero();
        assertThat(calls("close", gameId)).isEqualTo(1);
    }

    @Test
    @DisplayName("방을 여는 사이에 다른 게임의 공개를 내려도, 준비를 처음부터 다시 하지 않는다")
    void unpublishingAnotherGameDoesNotRestartJoin() throws Exception {
        long otherId = publishScript("");
        doAnswer(open -> {
            gameAppService.unpublish(owner, otherId);
            return open.callRealMethod();
        }).doCallRealMethod().when(dataStoreService).open(eq(gameId), any());

        join(gameId, "하준").next("init");

        assertThat(calls("open", gameId)).isEqualTo(1);
    }

    @Test
    @DisplayName("마지막 사람이 나가 닫히는 중인 방은, 그 순간 비공개로 바뀌어도 두 번 닫지 않는다")
    void t21() throws Exception {
        Client a = join(gameId, "하준");
        a.next("init");
        @SuppressWarnings("unchecked")
        Room room = ((Map<String, Room>) ReflectionTestUtils.getField(roomManager, "rooms")).values().stream()
                .filter(r -> r.key.startsWith(gameId + ":v")).findFirst().orElseThrow();
        synchronized (roomManager) {
            room.closed = true; // 방이 닫기로 정했지만 아직 목록에서 빠지기 전인 짧은 순간을 만든다
        }

        gameAppService.hide(gameId);

        a.messages.clear();
        a.next("tick"); // 이미 닫히는 중인 방은 건드리지 않는다
        assertThat(calls("close", gameId)).isZero();

        synchronized (roomManager) {
            room.closed = false;
        }
        a.session.close(); // 원래 하던 대로 스스로 닫힌다
        waitUntil(() -> calls("close", gameId) == 1);
    }

    @Test
    @DisplayName("방이 여러 개이고 버전이 달라도, 비공개로 바꾸면 그 게임의 방이 모두 닫히고 저장소를 방 수만큼 돌려준다")
    void t22() throws Exception {
        setMaxPlayers(1);
        Client a = join(gameId, "하준");
        a.next("init");
        Client b = join(gameId, "민재");
        b.next("init");
        gameAppService.publish(owner, gameId);
        Client c = join(gameId, "서연"); // 새 버전 방
        c.next("init");
        assertThat(roomManager.roomCount(gameId)).isEqualTo(3);

        gameAppService.hide(gameId);

        for (Client client : List.of(a, b, c)) assertThat(client.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        assertThat(roomManager.roomCount(gameId)).isZero();
        waitUntil(() -> calls("close") == 3);
        assertThat(calls("open")).isEqualTo(3);
    }

    @Test
    @DisplayName("데이터를 받지 않는 사람이 있어도 다른 사람은 계속 놀 수 있고, 비공개로 바꿀 때 나가면서 저장한 값도 남는다")
    void t23() throws Exception {
        // 0.05초마다 블록 700개의 색을 바꿔 많은 데이터를 보낸다
        long id = publishScript("""
                const ps = [];
                for (let i = 0; i < 700; i++) ps.push(workspace.create({ position: [i, 50, 0], size: [1, 1, 1] }));
                let on = false;
                every(0.05, () => { on = !on; for (const p of ps) p.color = on ? '#000000' : '#ffffff'; });
                players.onLeave((p) => datastore.set('나감:' + p.name, 1));""");
        AtomicInteger received = new AtomicInteger();
        String url = "ws://localhost:" + port + "/ws/play?ticket=";
        HttpClient http = HttpClient.newHttpClient();
        WebSocket good = http.newWebSocketBuilder().buildAsync(URI.create(url + playTicketService.issue(owner.getId(), "good", id, false)), new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                if (last) received.incrementAndGet();
                return WebSocket.Listener.super.onText(webSocket, data, last);
            }
        }).get(5, TimeUnit.SECONDS);
        waitUntil(() -> received.get() > 0);
        WebSocket frozen = http.newWebSocketBuilder().buildAsync(URI.create(url + playTicketService.issue(owner.getId(), "frozen", id, false)), new WebSocket.Listener() {
            @Override
            public void onOpen(WebSocket webSocket) {
                // request 를 부르지 않으면 아무것도 읽지 않는다
            }
        }).get(5, TimeUnit.SECONDS);
        try {
            Thread.sleep(3000); // 보낸 데이터가 쌓여 더 보낼 수 없게 될 때까지
            received.set(0);
            Thread.sleep(1000);
            assertThat(received.get()).isGreaterThan(5); // 정상이면 20개쯤 온다

            gameAppService.hide(id);
            waitUntil(() -> savedKeys(id).contains("나감:good"));
        } finally {
            good.abort();
            frozen.abort();
        }
    }

    @Test
    @DisplayName("글자가 많은 큰 맵(512KB 이상)을 천천히 받아도 연결이 끊기지 않고, 맵을 다 받은 뒤 틱이 온다")
    void t40() throws Exception {
        Place place = Place.template("3d");
        for (int i = place.parts.size(); i < Place.MAX_PARTS; i++) {
            Part part = new Part();
            part.id = "big" + i;
            part.text = "가".repeat(80);
            place.parts.add(part);
        }
        long id = gameAppService.create(owner, "큰 맵", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        List<String> received = Collections.synchronizedList(new ArrayList<>());
        CompletableFuture<Integer> closed = new CompletableFuture<>();
        String url = "ws://localhost:" + port + "/ws/play?ticket=" + playTicketService.issue(owner.getId(), "느린사람", id, false);
        WebSocket slow = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(url), new WebSocket.Listener() {
            final StringBuilder text = new StringBuilder();

            @Override
            public void onOpen(WebSocket webSocket) {
                // 아래에서 request 를 부를 때까지 읽지 않는다
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                text.append(data);
                if (last) {
                    received.add(text.toString());
                    text.setLength(0);
                }
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                closed.complete(statusCode);
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                closed.completeExceptionally(error);
            }
        }).get(5, TimeUnit.SECONDS);
        try {
            Thread.sleep(1000);
            slow.request(Long.MAX_VALUE);
            waitUntil(() -> received.size() > 5 || closed.isDone());

            assertThat(closed).isNotDone();
            JsonNode init = mapper.readTree(received.getFirst());
            assertThat(init.path("t").asString()).isEqualTo("init");
            assertThat(init.path("parts").size()).isEqualTo(Place.MAX_PARTS);
            assertThat(received.getFirst().getBytes(StandardCharsets.UTF_8).length).isGreaterThan(Outbox.MAX_PENDING_BYTES);
            assertThat(List.copyOf(received)).anyMatch(m -> m.startsWith("{\"t\":\"tick\""));
        } finally {
            slow.abort();
        }
    }

    @Test
    @DisplayName("방이 닫힌 뒤 도착한 메시지는 예외 없이 버린다")
    void t24() throws Exception {
        join(gameId, "하준").next("init");
        @SuppressWarnings("unchecked")
        Room room = ((Map<String, Room>) ReflectionTestUtils.getField(roomManager, "rooms")).values().iterator().next();
        ExecutorService loop = (ExecutorService) ReflectionTestUtils.getField(room, "loop");

        gameAppService.hide(gameId);
        waitUntil(loop::isShutdown);

        assertThatCode(() -> room.enqueueMessage("아무나", "{}")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("반쪽짜리 이모지 글자를 채팅이나 스크립트가 보내도 방이 멈추지 않고, 온전한 이모지는 그대로 간다")
    void t25() throws Exception {
        long id = publishScript("players.onChat(() => broadcast('가\\ud800나🍎'));");
        Client a = join(id, "하준");
        Client b = join(id, "민재");
        a.next("init");
        b.next("init");

        Thread.sleep(400);
        a.session.sendMessage(new TextMessage("{\"t\":\"chat\",\"text\":\"x\\ud800y🍎\"}"));

        for (Client c : List.of(a, b)) {
            assertThat(c.next("chat").path("text").asString()).isEqualTo("x y🍎");
            assertThat(c.next("msg").path("text").asString()).isEqualTo("가\uFFFD나🍎");
            c.next("tick");
        }
    }

    @Test
    @DisplayName("나갈 때 하는 일이 모두 합쳐 3초를 넘으면 스크립트를 멈추고 로그를 남긴다. 그 전에 저장한 값은 남는다")
    void t26(CapturedOutput output) throws Exception {
        // 한 명에 0.9초. 스크립트의 2초 제한에는 걸리지 않는다
        long id = publishScript("""
                players.onLeave((p) => {
                  const start = Date.now();
                  while (Date.now() - start < 900) /^(a+)+\\1b$/.test('a'.repeat(16));
                  datastore.set('나감:' + p.name, 1);
                });""");
        for (int i = 0; i < 5; i++) join(id, "p" + i).next("init");

        gameAppService.hide(id);

        waitUntil(() -> calls("close", id) == calls("open", id));
        waitUntil(() -> !savedKeys(id).isEmpty());
        assertThat(savedKeys(id)).hasSizeLessThan(5);
        assertThat(output).contains("초 안에 끝나지 않아 스크립트를 멈춥니다");
    }

    Set<String> savedKeys(long id) {
        return dataStoreEntryRepository.findByGameAppIdAndScope(id, DataStoreScope.LIVE).stream()
                .map(DataStoreEntry::getKey).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("속도 바꾸기: 그 플레이어에게만 마지막 값을 한 번 보내고, 가장 빠르게 걷고 뛰어도 서버가 되돌리지 않는다")
    void movement() throws Exception {
        long id = publishScript("""
                players.onChat((player) => {
                  player.walkSpeed = 10;
                  player.walkSpeed = 50;
                  player.jumpPower = 60;
                  players.all().find((other) => other !== player).message('확인');
                });
                """);
        Client a = join(id, "하준");
        Client b = join(id, "서연");
        JsonNode init = a.next("init");
        b.next("init");

        a.send(Map.of("t", "chat", "text", "빠르게"));
        JsonNode movement = a.next("movement");
        assertThat(movement.path("walkSpeed").asDouble()).isEqualTo(50);
        assertThat(movement.path("jumpPower").asDouble()).isEqualTo(60);

        // 화면처럼 0.05초마다 위치를 보낸다. 텔레포트가 오지 않으면 받아들인 것이다
        double[] pos = {0, 0, 0};
        for (JsonNode player : init.path("players"))
            if (player.path("id").asString().equals(init.path("you").asString()))
                for (int i = 0; i < 3; i++) pos[i] = player.path("p").get(i).asDouble();
        for (int i = 0; i < 12; i++) {
            Thread.sleep(50);
            pos[0] += 50 * 0.05;
            pos[1] += 60 * 0.05;
            a.send(Map.of("t", "pos", "n", init.path("n").asInt(), "p", pos, "r", 0));
        }
        Thread.sleep(150);
        assertThat(a.messages).extracting(m -> m.path("t").asString()).contains("tick").doesNotContain("teleport", "movement");
        assertThat(b.messages).extracting(m -> m.path("t").asString()).contains("msg").doesNotContain("movement");
    }

    @Test
    @DisplayName("튕기기: 순간이동한 뒤에 마지막 값만 그 플레이어에게 보내고, 순간이동하기 전에 튕긴 것은 버린다")
    void launch() throws Exception {
        long id = publishScript("""
                players.onChat((player, text) => {
                  player.launch(10);
                  if (text === '되살리기') player.respawn();
                  else player.teleport([0, 20, 0]);
                  if (text === '튕기기') { player.launch(20); player.launch(30); }
                  player.variableJump = true;
                });
                """);
        Client a = join(id, "하준");
        Client b = join(id, "서연");
        a.next("init");
        b.next("init");

        for (String text : List.of("옮기기", "되살리기")) {
            a.chat(text);
            a.next("teleport");
            assertThat(a.next("movement").path("variableJump").asBoolean()).isTrue();
            Thread.sleep(150);
            assertThat(a.messages).extracting(m -> m.path("t").asString()).contains("tick").doesNotContain("launch");
        }

        a.chat("튕기기");
        a.next("teleport");
        assertThat(a.next("launch").path("power").asDouble()).isEqualTo(30);
        Thread.sleep(150);
        assertThat(a.messages).extracting(m -> m.path("t").asString()).contains("tick").doesNotContain("launch");
        assertThat(b.messages).extracting(m -> m.path("t").asString()).contains("tick").doesNotContain("launch");
    }

    @Test
    @DisplayName("속도 바꾸기: 다시 연결하면 처음 값에서 시작하고, onJoin 에서 정한 값을 새 연결에 다시 보낸다")
    void movementAfterReconnect() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  player.message(player.walkSpeed + ' ' + player.jumpPower);
                  player.walkSpeed = 30;
                });
                players.onChat((player) => { player.jumpPower = 60; });
                """);
        Client before = join(id, "하준");
        before.next("movement");
        before.send(Map.of("t", "chat", "text", "높이"));
        assertThat(before.next("movement").path("jumpPower").asDouble()).isEqualTo(60);

        // 신호 없이 끊기면 옛 연결이 방에 남은 채로 다시 들어온다
        Client after = join(id, "하준");
        assertThat(after.nextText()).isEqualTo("16 22");
        JsonNode movement = after.next("movement");
        assertThat(movement.path("walkSpeed").asDouble()).isEqualTo(30);
        assertThat(movement.path("jumpPower").asDouble()).isEqualTo(22);
    }

    @Test
    @DisplayName("질문: 물은 사람에게만 보이고, 보낸 질문의 선택지만 한 번 받고, 시간이 지나면 닫는다")
    void ask() throws Exception {
        long id = publishScript("""
                players.onChat(async (player, text) => {
                  if (text === '빨리') { player.message('답 ' + await player.ask('빨리!', ['O'], 0.3)); return; }
                  player.ask('바뀔 질문', ['X']);
                  const pick = await player.ask('가'.repeat(101), ['쉬움', '나'.repeat(31)]);
                  player.message('답 ' + pick.length);
                });
                """);
        Client a = join(id, "하준");
        Client b = join(id, "서연");
        a.next("init");
        b.next("init");

        a.send(Map.of("t", "answer", "id", 1, "choice", 0)); // 묻지 않았는데 보낸 답
        a.chat("시작");
        JsonNode question = a.next("question").path("question");
        assertThat(question.path("text").asString()).isEqualTo("가".repeat(100));
        assertThat(question.path("choices")).extracting(JsonNode::asString).containsExactly("쉬움", "나".repeat(30));

        int askId = question.path("id").asInt();
        a.send(Map.of("t", "answer", "id", askId - 1, "choice", 0));
        a.send(Map.of("t", "answer", "id", askId, "choice", 2));
        a.send(Map.of("t", "answer", "id", askId, "choice", -1));
        b.send(Map.of("t", "answer", "id", askId, "choice", 0));
        a.send(Map.of("t", "answer", "id", askId, "choice", 1));
        a.send(Map.of("t", "answer", "id", askId, "choice", 0));
        assertThat(a.nextText()).isEqualTo("답 31"); // 스크립트에는 자르지 않은 선택지를 준다

        a.chat("빨리");
        assertThat(a.next("question").path("question").path("text").asString()).isEqualTo("빨리!");
        assertThat(a.nextText()).isEqualTo("답 null"); // 스크립트의 메시지는 바로, 질문을 닫는 것은 틱 끝에 보낸다
        assertThat(a.next("question").path("question").isNull()).isTrue();
        assertThat(b.messages).noneMatch(m -> m.path("t").asString().equals("question"));
    }
    @Test
    @DisplayName("질문: 누른 답을 알리기 전에 새 질문으로 바뀌어도, 앞의 ask 는 그 답을 받는다")
    void askAnsweredThenReplaced() throws Exception {
        long id = publishScript("""
                const long = 'a'.repeat(1000000); // 빈 반복은 문장 수 제한에 걸리므로 긴 글자를 찾으며 시간을 보낸다
                players.onKey('K', (player) => {
                  player.ask('첫째', ['O']).then((pick) => player.message('첫째 ' + pick));
                  const end = Date.now() + 600;
                  while (Date.now() < end) long.indexOf('b');
                });
                players.onChat((player) => { player.ask('둘째', ['X']).then((pick) => player.message('둘째 ' + pick)); });
                """);
        Client a = join(id, "하준");
        a.next("init");
        a.send(Map.of("t", "key", "key", "K"));
        a.send(Map.of("t", "answer", "id", a.next("question").path("question").path("id").asInt(), "choice", 0));
        a.chat("새 질문"); // 방이 아직 쉬고 있어 앞의 답은 스크립트에 알리지 않았다
        assertThat(a.nextText()).isEqualTo("첫째 O");
        a.send(Map.of("t", "answer", "id", a.next("question").path("question").path("id").asInt(), "choice", 0));
        assertThat(a.nextText()).isEqualTo("둘째 X");
    }

    @Test
    @DisplayName("질문: 느린 스크립트 때문에 방이 쉬는 동안 시간이 끝나도, 그 전에 누른 답을 준다")
    void askAnsweredWhileResting() throws Exception {
        long id = publishScript("""
                const long = 'a'.repeat(1000000); // 빈 반복은 문장 수 제한에 걸리므로 긴 글자를 찾으며 시간을 보낸다
                players.onKey('K', async (player) => {
                  const pick = player.ask('빨리!', ['O'], 0.9);
                  const end = Date.now() + 600;
                  while (Date.now() < end) long.indexOf('b');
                  player.message('답 ' + await pick);
                });
                """);
        Client a = join(id, "하준");
        a.next("init");
        a.send(Map.of("t", "key", "key", "K"));
        int askId = a.next("question").path("question").path("id").asInt();
        a.send(Map.of("t", "answer", "id", askId, "choice", 0));
        assertThat(a.nextText()).isEqualTo("답 O");
    }


    @Test
    @DisplayName("화면 글자: 그 플레이어에게만 마지막 값을 한 번 보내고, 값이 그대로면 보내지 않으며, 긴 글자는 자른다")
    void screenText() throws Exception {
        long id = publishScript("""
                const actions = {
                  표시: (player) => { player.screenText = '준비'; player.screenText = '1라운드\\n남은 시간 30초'; },
                  그대로: (player) => { const now = player.screenText; player.screenText = ''; player.screenText = now; },
                  길게: (player) => { player.screenText = '가'.repeat(99) + '😀'; },
                  여러줄: (player) => { player.screenText = '1\\n2\\n\\n4\\n5\\n6'; },
                  지우기: (player) => { player.screenText = ''; },
                };
                players.onChat((player, text) => {
                  actions[text](player);
                  players.all().forEach((p) => p.message(player.screenText));
                });
                """);
        Client a = join(id, "하준");
        Client b = join(id, "서연");
        a.next("init");
        b.next("init");

        a.chat("표시");
        assertThat(a.next("screenText").path("text").asString()).isEqualTo("1라운드\n남은 시간 30초");
        // 그대로인 값을 보냈다면 다음 screenText 가 "길게"의 값이 아니다
        a.chat("그대로");
        a.chat("길게");
        assertThat(a.next("screenText").path("text").asString()).isEqualTo("가".repeat(99));
        a.chat("여러줄");
        assertThat(a.nextText()).isEqualTo("1\n2\n\n4\n5"); // 읽어도 자른 값이다
        assertThat(a.next("screenText").path("text").asString()).isEqualTo("1\n2\n\n4\n5");
        a.chat("지우기");
        assertThat(a.next("screenText").path("text").asString()).isEmpty();
        assertThat(b.messages).extracting(m -> m.path("t").asString()).contains("msg").doesNotContain("screenText");
    }

    @Test
    @DisplayName("플레이어 색: 바뀐 때만 tick 으로 모두에게 알리고, 나중에 들어온 사람은 init 으로 받는다")
    void playerColor() throws Exception {
        long id = publishScript("""
                players.onChat((player) => {
                  player.message(player.color);
                  player.color = '#00ff00';
                  player.color = '#ff0000';
                });
                """);
        Client a = join(id, "하준");
        String first = a.next("init").path("players").get(0).path("color").asString();
        Client b = join(id, "서연");
        b.next("init");

        a.chat("바꾸기");
        assertThat(a.nextText()).isEqualTo(first);
        JsonNode colors = b.nextTickWith("colors").path("colors");
        assertThat(colors).hasSize(1);
        assertThat(colors.get(0).path("color").asString()).isEqualTo("#ff0000");
        assertThat(b.next("tick").has("colors")).isFalse();

        assertThat(join(id, "지우").next("init").path("players").get(0).path("color").asString()).isEqualTo("#ff0000");
    }

    @Test
    @DisplayName("플레이어 투명도: 보이는 값이 바뀐 때만 tick 으로 모두에게 알리고, 나중에 들어온 사람은 init 으로 받는다")
    void playerTransparency() throws Exception {
        long id = publishScript("""
                players.onChat((player, text) => {
                  player.transparency = Number(text);
                  player.message(String(player.transparency));
                });
                """);
        Client a = join(id, "하준");
        assertThat(a.next("init").path("players").get(0).path("transparency").asDouble(-1)).isZero();
        Client b = join(id, "서연");
        b.next("init");
        assertThat(a.next("join").path("player").path("transparency").asDouble(-1)).isZero();

        a.chat("0.501");
        JsonNode changed = b.nextTickWith("transparencies").path("transparencies");
        assertThat(changed).hasSize(1);
        assertThat(changed.get(0).path("transparency").asDouble()).isEqualTo(0.5);
        assertThat(b.next("tick").has("transparencies")).isFalse();
        assertThat(a.nextText()).isEqualTo("0.501"); // 읽으면 반올림하지 않은 값이라, 아주 조금씩 더해도 쌓인다

        // 반올림해서 같은 0.502 를 보냈다면 다음 값이 1 이 아니다
        a.chat("0.502");
        a.chat("1");
        assertThat(b.nextTickWith("transparencies").path("transparencies").get(0).path("transparency").asDouble()).isEqualTo(1);

        assertThat(join(id, "지우").next("init").path("players").get(0).path("transparency").asDouble()).isEqualTo(1);
    }

    @Test
    @DisplayName("플레이어 크기: 그 사람의 화면이 커졌다고 알린 때부터 닿음 판정과 다른 사람 화면이 바뀌고, 스크립트가 정하지 않은 크기는 받지 않는다")
    void playerScale() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  const [x, y, z] = player.position;
                  const add = (name, dy) => workspace.create({ position: [x, y + dy, z], size: [1, 1, 1], canCollide: false })
                    .onTouched((p) => broadcast('닿음 ' + name));
                  if (player.name !== '하준') return;
                  player.respawnPosition = [x, y, z];
                  add('머리 위', 4);
                  add('발밑', -3.5); // 중심이 올라가기 전에 커진 크기로 재면 닿는다
                });
                players.onChat((player, text) => {
                  if (text === '제자리') player.teleport(player.respawnPosition);
                  else if (text === '시작 지점') { player.respawnPosition = null; player.respawn(); }
                  else player.scale = Number(text);
                });
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        assertThat(init.path("players").get(0).path("scale").asDouble()).isEqualTo(1);
        int n = init.path("n").asInt();
        double[] start = new double[3];
        for (int i = 0; i < 3; i++) start[i] = init.path("players").get(0).path("p").get(i).asDouble();
        Client b = join(id, "서연");
        b.next("init");
        String playerId = init.path("you").asString();

        a.chat("2");
        assertThat(a.next("scale").path("scale").asDouble()).isEqualTo(2);
        sendScale(a, n, start, 0, 1.7); // 스크립트가 정하지 않은 크기
        sendScale(a, n, start, 2, 2);
        JsonNode grown = b.nextTickWith("scales");
        assertThat(grown.path("scales")).hasSize(1);
        assertThat(grown.path("scales").get(0).path("id").asString()).isEqualTo(playerId);
        assertThat(grown.path("scales").get(0).path("scale").asDouble()).isEqualTo(2);
        assertThat(b.next("tick").has("scales")).isFalse();
        assertThat(a.nextText()).isEqualTo("닿음 머리 위");
        for (JsonNode player : join(id, "지우").next("init").path("players"))
            assertThat(player.path("scale").asDouble()).isEqualTo(player.path("id").asString().equals(playerId) ? 2 : 1);

        // 화면이 2 로 커졌다고 알리기 전에 스크립트가 또 바꿔도, 늦게 온 답을 순서대로 받는다
        a.chat("2.5");
        assertThat(a.next("scale").path("scale").asDouble()).isEqualTo(2.5);
        a.chat("3");
        assertThat(a.next("scale").path("scale").asDouble()).isEqualTo(3);
        sendScale(a, n, start, 3, 2.5);
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(2.5);
        sendScale(a, n, start, 4, 3);
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(3);

        // 처음 크기에 맞춘 자리로 순간이동하면 커진 발이 바닥에 묻힌다. 서버도 바로 처음 크기로 재야 바닥 아래에 닿지 않는다
        a.chat("제자리");
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(1);
        n = a.next("teleport").path("n").asInt();
        sendScale(a, n, start, 4, 3);
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(3);

        // 시작 지점에서도 처음 크기의 자리에 놓는다. 커진 크기에 맞춰 높이 놓으면 천장이 낮을 때 지붕 위로 올라간다
        a.chat("시작 지점");
        JsonNode respawned = a.next("teleport");
        n = respawned.path("n").asInt();
        assertThat(respawned.path("p").get(1).asDouble()).isEqualTo(start[1]);
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(1);

        sendScale(a, n, start, 4, 3);
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(3);
        sendScale(a, n, start, 0, 1);
        assertThat(b.nextTickWith("scales").path("scales").get(0).path("scale").asDouble()).isEqualTo(1);
        assertThat(a.received).noneMatch(m -> m.contains("닿음 발밑"));
    }

    private void sendScale(Client client, int n, double[] start, double lift, double scale) throws Exception {
        client.send(Map.of("t", "pos", "n", n, "p", new double[] {start[0], start[1] + lift, start[2]}, "r", 0, "s", scale));
    }

    @Test
    @DisplayName("블록 모양: 맵에 놓은 모양과 스크립트로 바꾼 모양을 화면에 보내고, 없거나 모르는 값은 상자로 보낸다")
    void partShape() throws Exception {
        Place place = Place.template("3d");
        Map<String, String> shapes = new HashMap<>();
        shapes.put("ball", "Ball");
        shapes.put("old", null);
        shapes.put("unknown", "Cone");
        shapes.forEach((partId, shape) -> {
            Part part = new Part();
            part.id = partId;
            part.shape = shape;
            place.parts.add(part);
        });
        place.script = """
                let part;
                players.onChat((player) => {
                  if (part) part.shape = 'Cylinder';
                  else part = workspace.create({ shape: 'Ball' });
                });
                """;
        long id = gameAppService.create(owner, "모양 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        Client a = join(id, "하준");
        Map<String, String> sent = new HashMap<>();
        a.next("init").path("parts").forEach(p -> sent.put(p.path("id").asString(), p.path("shape").asString()));
        assertThat(sent).containsEntry("ball", "Ball").containsEntry("old", "Block").containsEntry("unknown", "Block");

        a.chat("만들기");
        assertThat(nextChangedPart(a).path("shape").asString()).isEqualTo("Ball");
        a.chat("바꾸기");
        JsonNode changed = nextChangedPart(a);
        assertThat(changed.path("shape").asString()).isEqualTo("Cylinder");
        assertThat(changed.has("locked")).isFalse(); // 에디터에서만 쓰는 값은 tick 에서도 뺀다
    }

    @Test
    @DisplayName("블록의 그리는 순서: 맵에 놓은 값과 스크립트로 만들고 바꾼 값을 화면에 보낸다")
    void partLayer() throws Exception {
        Place place = Place.template("2d");
        place.parts.get(1).layer = -2;
        place.script = """
                let part;
                players.onChat((player) => {
                  if (part) part.layer = -1;
                  else part = workspace.create({ layer: 3 });
                });
                """;
        long id = gameAppService.create(owner, "순서 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        Client a = join(id, "하준");
        JsonNode parts = a.next("init").path("parts");
        assertThat(parts.get(0).path("layer").asInt(99)).isZero();
        assertThat(parts.get(1).path("layer").asInt()).isEqualTo(-2);

        a.chat("만들기");
        assertThat(nextChangedPart(a).path("layer").asInt()).isEqualTo(3);
        a.chat("바꾸기");
        assertThat(nextChangedPart(a).path("layer").asInt()).isEqualTo(-1);
    }

    /** 바뀐 블록이 담긴 상태가 올 때까지 기다린다. 상태는 계속 오므로 시간을 따로 잰다 */
    private JsonNode nextChangedPart(Client client) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode tick = client.next("tick");
            if (tick.has("parts")) return tick.path("parts").get(0);
        }
        throw new AssertionError("5초 안에 바뀐 블록이 오지 않았습니다");
    }

    @Test
    @DisplayName("화면 글자: 다시 연결하면 빈 값에서 시작하고, onJoin 에서 정한 값을 새 연결에 보낸다")
    void screenTextAfterReconnect() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  player.message('[' + player.screenText + ']');
                  player.screenText = '1라운드';
                });
                """);
        join(id, "하준").next("screenText");

        // 신호 없이 끊기면 옛 연결이 방에 남은 채로 다시 들어온다
        Client after = join(id, "하준");
        assertThat(after.nextText()).isEqualTo("[]");
        assertThat(after.next("screenText").path("text").asString()).isEqualTo("1라운드");
    }

    @Test
    @DisplayName("닿음: 한 틱 사이에 지나친 얇은 블록은 닿은 것이고, 뛰어넘은 블록과 순간이동으로 건너뛴 블록은 아니다. 지나간 순서대로 알린다")
    void touchWhilePassing() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  const [x, y, z] = player.position;
                  const add = (name, dx) => workspace.create({ name, position: [x + dx, y, z], size: [0.2, 1, 1], canCollide: false })
                    .onTouched((p, part) => {
                      p.message(part.name);
                      if (name === '문') p.teleport([x + 60, y, z]);
                    });
                  add('문 뒤의 용암', 37); // 맵에는 먼저 놓였지만 나중에 지나간다
                  add('선', 5);
                  add('용암', 20);
                  add('문', 35);
                  add('건너뜀', 50);
                  add('끝', 65);
                });
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        double[] start = new double[3];
        for (int i = 0; i < 3; i++) start[i] = init.path("players").get(0).path("p").get(i).asDouble();
        Thread.sleep(1000); // 한꺼번에 움직일 수 있는 거리가 쌓이게 기다린다

        // 위치가 몰려 와서 한 틱에 모두 처리되는 경우. {가로, 높이}
        double[][] moves = {{10, 0}, {10, 8}, {30, 8}, {30, 0}, {40, 0}};
        for (double[] move : moves) sendPosition(a, init.path("n").asInt(), start, move);
        assertThat(a.nextText()).isEqualTo("선");
        assertThat(a.nextText()).isEqualTo("문");

        int n = a.next("teleport").path("n").asInt();
        Thread.sleep(200);
        sendPosition(a, n, start, new double[] {70, 0});
        assertThat(a.nextText()).isEqualTo("끝");
    }

    @Test
    @DisplayName("되살아나기: 떨어지거나 respawn 을 부르면 정한 자리로 가고 onRespawn 을 한 번 실행한다. null 이면 시작 지점으로 간다. 순간이동에는 실행하지 않는다")
    void respawnPosition() throws Exception {
        long id = publishScript("""
                let count = 0;
                players.onRespawn((player) => player.message('되살아남 ' + ++count + ' ' + player.position));
                const actions = {
                  정하기: (player) => { player.respawnPosition = [30, 40, 5]; },
                  순간이동: (player) => player.teleport([0, 50, 0]),
                  낭떠러지: (player) => player.teleport([0, -90, 0]),
                  두번: (player) => { player.respawn(); player.respawn(); },
                  지우기: (player) => { player.respawnPosition = null; player.respawn(); },
                  확인: (player) => player.message('확인 ' + count),
                };
                players.onChat((player, text) => actions[text](player));
                """);
        Client a = join(id, "하준");
        JsonNode start = a.next("init").path("players").get(0).path("p");

        a.chat("정하기");
        a.chat("순간이동");
        a.chat("확인");
        assertThat(a.nextText()).isEqualTo("확인 0");
        a.chat("낭떠러지");
        assertThat(a.nextText()).isEqualTo("되살아남 1 30,40,5");
        a.chat("두번");
        assertThat(a.nextText()).isEqualTo("되살아남 2 30,40,5");
        a.chat("지우기");
        assertThat(a.nextText()).startsWith("되살아남 3 " + start.get(0).asInt() + ",").doesNotContain("30,40,5");
        a.chat("확인");
        assertThat(a.nextText()).isEqualTo("확인 3");
    }

    @Test
    @DisplayName("되살아나기: 2D 게임에서는 정한 자리의 z 를 0 으로 맞춘다")
    void respawnPositionIn2d() throws Exception {
        long id = publishScript("""
                players.onChat((player) => { player.respawnPosition = [1, 5, 9]; player.respawn(); });
                """, "2d");
        Client a = join(id, "하준");

        a.chat("되살아나기");
        assertThat(a.next("teleport").path("p").toString()).isEqualTo("[1.0,5.0,0.0]");
    }

    @Test
    @DisplayName("되살아나기: onRespawn 이 다시 respawn 을 불러도 방이 멈추지 않고 다른 사람의 채팅을 처리한다")
    void respawnInsideOnRespawn() throws Exception {
        long id = publishScript("""
                players.onRespawn((player) => player.respawn());
                players.onChat((player, text) => {
                  if (text === '시작') player.respawn();
                  else player.message('답 ' + text);
                });
                """);
        Client a = join(id, "하준");
        Client b = join(id, "서연");
        a.next("init");
        b.next("init");

        a.chat("시작");
        for (int i = 0; i < 3; i++) a.next("teleport");
        b.chat("안녕");
        assertThat(b.nextText()).isEqualTo("답 안녕");
    }

    @Test
    @DisplayName("닿음: 밟은 블록 위로 순간이동시켜도 계속 닿아 있는 것이라 한 번만 알린다")
    void touchTeleportsOntoSamePart() throws Exception {
        long id = publishScript("""
                let count = 0;
                players.onJoin((player) => {
                  const [x, y, z] = player.position;
                  workspace.create({ position: [x + 5, y, z], size: [2, 1, 1], canCollide: false }).onTouched((p, part) => {
                    count++;
                    p.teleport(part.position);
                  });
                });
                players.onChat((player) => player.message('닿음 ' + count));
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        double[] start = new double[3];
        for (int i = 0; i < 3; i++) start[i] = init.path("players").get(0).path("p").get(i).asDouble();

        Thread.sleep(200); // 한꺼번에 움직일 수 있는 거리가 쌓이게 기다린다
        sendPosition(a, init.path("n").asInt(), start, new double[] {3.5, 0});
        a.next("teleport");
        Thread.sleep(Room.TICK_MS * 4);
        a.send(Map.of("t", "chat", "text", "몇 번?"));
        assertThat(a.nextText()).isEqualTo("닿음 1");
    }

    @Test
    @DisplayName("닿은 면: 캐릭터가 움직인 쪽이나 블록이 다가온 쪽의 면을 셋째 값으로 준다. 블록이 멀리서 순간이동해 오면 가장 얕게 겹친 면이고, 끝에는 없다")
    void touchedSide() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  const [x, y, z] = player.position;
                  const add = (name, position, size) => {
                    const part = workspace.create({ name, position, size, canCollide: false });
                    part.onTouched((p, part, side) => p.message(name + ' ' + side));
                    part.onTouchEnded((...args) => player.message(name + ' 끝 ' + args.length));
                    return part;
                  };
                  add('상자', [x + 20, y, z], [2, 2, 2]);
                  const enemy = add('적', [x - 7, y + 1, z], [6, 1, 6]);
                  const commands = {
                    구르기: () => enemy.moveTo([x - 0.5, y + 1, z], 0.05),
                    옮기기: () => { enemy.position = [x + 0.5, y + 1, z]; },
                    치우기: () => { enemy.position = [x - 30, y + 1, z]; },
                  };
                  players.onChat((p, text) => commands[text]());
                });
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        double[] start = new double[3];
        for (int i = 0; i < 3; i++) start[i] = init.path("players").get(0).path("p").get(i).asDouble();

        a.chat("구르기"); // 왼쪽에서 와서 캐릭터는 블록의 오른쪽 면에 닿는다. 깊이 겹쳐서 위아래가 더 얕다
        assertThat(a.nextText()).isEqualTo("적 right");
        a.chat("치우기");
        assertThat(a.nextText()).isEqualTo("적 끝 2");
        a.chat("옮기기");
        assertThat(a.nextText()).isEqualTo("적 bottom");
        a.chat("치우기");
        assertThat(a.nextText()).isEqualTo("적 끝 2");

        Thread.sleep(1000); // 한꺼번에 움직일 수 있는 거리가 쌓이게 기다린다
        sendPosition(a, init.path("n").asInt(), start, new double[] {20, 8});
        sendPosition(a, init.path("n").asInt(), start, new double[] {20, 0}); // 위에서 떨어져 깊이 들어간다
        assertThat(a.nextText()).isEqualTo("상자 top");
    }

    @Test
    @DisplayName("닿은 면: 앞 사람의 onTouched 가 옮긴 블록은 뒤의 사람에게 한 번만 움직인 것으로 센다")
    void touchedSideAfterHandlerMoves() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  if (players.all().length === 1) return;
                  const [x, y, z] = player.position;
                  player.teleport([x + 6, y, z]);
                  // 하준에게 닿으면 to 로 옮기고, next 가 있으면 다음 틱에 거기로 또 옮긴다
                  const start = (to, next) => {
                    const part = workspace.create({ position: [x, y, z], size: [1, 1, 1], canCollide: false });
                    part.onTouched((p, _, side) => {
                      if (p === player) return broadcast(side);
                      part.position = to;
                      if (next) after(0.01, () => { part.position = next; });
                    });
                  };
                  const commands = {
                    바로: () => start([x + 6, y + 1.8, z]),
                    나중에: () => start([x + 6, y + 4, z], [x + 6, y + 2.2, z]),
                  };
                  players.onChat((p, text) => commands[text]());
                });
                """);
        Client a = join(id, "하준");
        a.next("init");
        Client b = join(id, "서연");
        b.next("teleport");

        a.chat("바로"); // 같은 틱에 왼쪽에서 와서 닿는다. 자리만 보면 머리 쪽이 더 얕다
        assertThat(a.nextText()).isEqualTo("right");
        a.chat("나중에"); // 머리 위로 옮겨 온 것은 이미 보았으므로, 다음 틱에는 위에서 내려온 것이다
        assertThat(a.nextText()).isEqualTo("bottom");
    }

    @Test
    @DisplayName("닿음 끝: 지나가거나 순간이동하거나 블록이 옮겨져 떨어지면 알린다. 제자리 순간이동과 블록 삭제는 알리지 않는다")
    void touchEnded() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  const [x, y, z] = player.position;
                  const add = (name, dx) => {
                    const part = workspace.create({ name, position: [x + dx, y, z], size: [0.2, 1, 1], canCollide: false });
                    part.onTouched((p) => p.message('닿음 ' + name));
                    part.onTouchEnded((p) => p.message('끝 ' + name));
                    return part;
                  };
                  add('선', 5);
                  add('발판', 15);
                  const plate = add('판', 40);
                  const commands = {
                    제자리: () => player.teleport(player.position),
                    순간이동: () => player.teleport([x + 40, y, z]),
                    치우기: () => { plate.position = [x + 60, y, z]; },
                    되돌리기: () => { plate.position = [x + 40, y, z]; },
                    지우기: () => plate.destroy(),
                    확인: () => player.message('확인'),
                  };
                  players.onChat((p, text) => commands[text]());
                });
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        double[] start = new double[3];
        for (int i = 0; i < 3; i++) start[i] = init.path("players").get(0).path("p").get(i).asDouble();
        Thread.sleep(1000); // 한꺼번에 움직일 수 있는 거리가 쌓이게 기다린다

        sendPosition(a, init.path("n").asInt(), start, new double[] {10, 0}); // 한 틱에 지나간다
        assertThat(a.nextText()).isEqualTo("닿음 선");
        assertThat(a.nextText()).isEqualTo("끝 선");
        sendPosition(a, init.path("n").asInt(), start, new double[] {15, 0});
        assertThat(a.nextText()).isEqualTo("닿음 발판");

        a.chat("제자리");
        a.chat("순간이동");
        assertThat(List.of(a.nextText(), a.nextText())).containsExactly("닿음 판", "끝 발판");
        a.chat("치우기");
        assertThat(a.nextText()).isEqualTo("끝 판");
        a.chat("되돌리기");
        assertThat(a.nextText()).isEqualTo("닿음 판");
        a.chat("지우기");
        a.chat("확인");
        assertThat(a.nextText()).isEqualTo("확인");
    }

    @Test
    @DisplayName("회원 번호: 다시 들어와도 같고 닉네임이 같은 다른 회원과는 다르다. 스크립트만 알고, 화면으로 가는 메시지에는 없다")
    void memberId() throws Exception {
        long id = publishScript("""
                players.onJoin((player) => {
                  const key = 'visits:' + player.memberId;
                  datastore.set(key, (datastore.get(key) || 0) + 1);
                  player.message(player.nickname + ' ' + datastore.get(key));
                  player.color = '#ff0000';
                });
                players.onLeave((player) => datastore.set('left:' + player.memberId, player.nickname));
                """);
        Member other = memberService.findByUsername("user2").get();
        Client a = join(id, "하준");
        assertThat(a.nextText()).isEqualTo("하준 1");

        Client b = join(id, false, other, "하준");
        assertThat(b.nextText()).isEqualTo("하준 1"); // 닉네임이 같아도 기록이 섞이지 않는다
        a.next("join");
        a.nextTickWith("colors");
        b.session.close();
        a.next("leave");

        Client again = join(id, false, other, "하준");
        assertThat(again.nextText()).isEqualTo("하준 2");
        waitUntil(() -> savedKeys(id).containsAll(
                Set.of("visits:" + owner.getId(), "visits:" + other.getId(), "left:" + other.getId())));
        for (Client client : List.of(a, b, again))
            assertThat(client.received.toArray(String[]::new)).isNotEmpty().noneMatch(text -> text.contains("memberId"));
    }

    @Test
    @DisplayName("닿음 끝: 나간 사람이 닿아 있던 블록은 onLeave 보다 먼저 그 사람 몫만 알린다")
    void touchEndedOnLeave() throws Exception {
        long id = publishScript("""
                let plate;
                players.onJoin((player) => {
                  player.setStat('점수', 7);
                  if (plate) return;
                  plate = workspace.create({ position: player.position, size: [1, 1, 1], canCollide: false });
                  plate.onTouched((p) => broadcast('닿음 ' + p.name));
                  plate.onTouchEnded((p) => {
                    p.setStat('점수', p.getStat('점수') + 1);
                    broadcast('끝 ' + p.name + ' ' + p.getStat('점수'));
                  });
                });
                players.onLeave((player) => broadcast('퇴장 ' + player.name));
                """);
        Client a = join(id, "하준");
        assertThat(a.nextText()).isEqualTo("닿음 하준");
        Client b = join(id, "서연");
        assertThat(a.nextText()).isEqualTo("닿음 서연");

        b.session.close();
        assertThat(a.nextText()).isEqualTo("끝 서연 8");
        assertThat(a.nextText()).isEqualTo("퇴장 서연");
    }

    @Test
    @DisplayName("닿아 있는 사람: onTouched 안에서는 들어 있고 onTouchEnded·onLeave 안에서는 없다. 옮겨 가기·순간이동·되살아나기·나가기 뒤에도 맞다")
    void touchingPlayers() throws Exception {
        long id = publishScript("""
                let plates;
                const show = () => plates.map((plate) => plate.touchingPlayers().map((p) => p.name).join('+') || '-').join(' ');
                players.onJoin((player) => {
                  const [x, y, z] = player.position;
                  player.respawnPosition = [x, y, z];
                  if (plates) return;
                  plates = [0, 10].map((dx) => workspace.create({ position: [x + dx, y, z], size: [1, 1, 1], canCollide: false }));
                  plates[1].onTouched(() => broadcast('닿음 ' + show()));
                  plates[1].onTouchEnded(() => broadcast('끝 ' + show()));
                  const commands = {
                    순간이동: (p) => p.teleport([x + 10, y, z]),
                    되살아나기: (p) => p.respawn(),
                    보기: () => broadcast(show()),
                  };
                  players.onChat((p, text) => commands[text](p));
                });
                players.onLeave(() => broadcast('퇴장 ' + show()));
                """);
        Client a = join(id, "하준");
        a.next("init");
        Client b = join(id, "서연");
        b.next("init");

        b.chat("보기"); // 이 블록에는 핸들러가 없다
        assertThat(a.nextText()).isEqualTo("하준+서연 -");
        b.chat("순간이동");
        assertThat(a.nextText()).isEqualTo("닿음 하준+서연 서연");
        a.chat("순간이동");
        assertThat(a.nextText()).isEqualTo("닿음 하준 하준+서연");
        a.chat("되살아나기");
        assertThat(a.nextText()).isEqualTo("끝 하준 서연");
        b.session.close();
        assertThat(a.nextText()).isEqualTo("끝 하준 -");
        assertThat(a.nextText()).isEqualTo("퇴장 하준 -");
    }

    @Test
    @DisplayName("닿아 있는 사람: 천천히 움직이는 발판이 다가오면 가만히 있어도 들어가고, 지나가는 동안 계속 들어 있다가 떠나면 빠진다")
    void touchingPlayersOnMovingPart() throws Exception {
        long id = publishScript("""
                players.onJoin(async (player) => {
                  const [x, y, z] = player.position;
                  const plate = workspace.create({ position: [x - 10, y, z], size: [8, 1, 1], canCollide: false });
                  const seen = [];
                  every(0.05, () => {
                    const count = plate.touchingPlayers().length;
                    if (seen.at(-1) !== count) seen.push(count);
                  });
                  await plate.moveTo([x + 10, y, z], 1);
                  after(0.2, () => player.message(seen.join()));
                });
                """);
        assertThat(join(id, "하준").nextText()).isEqualTo("0,1,0");
    }

    private void sendPosition(Client client, int n, double[] start, double[] move) throws Exception {
        double[] pos = {start[0] + move[0], start[1] + move[1], start[2]};
        client.send(Map.of("t", "pos", "n", n, "p", pos, "r", 0));
    }

    @Test
    @DisplayName("천천히 옮기기: 움직이는 동안 중간 자리를 보내고, 정한 시간이 지나면 정확히 도착해 await 다음이 실행된다. 색을 바꿔도 끊기지 않는다")
    void moveTo() throws Exception {
        long id = publishScript("""
                players.onJoin(async (player) => {
                  const part = workspace.create({ position: [20, 5, 0] });
                  let between = false;
                  every(0.05, () => {
                    const [x] = part.position;
                    if (x > 20 && x < 30) between = true;
                  });
                  after(0.2, () => { part.color = '#000000'; });
                  player.message(part.id);
                  const arrived = await part.moveTo([30, 7.3, 0], 2);
                  player.message([arrived, between, ...part.position].join(' '));
                });
                """);
        long start = System.nanoTime();
        Client a = join(id, "하준");
        String partId = a.nextText();

        List<Double> xs = new ArrayList<>();
        String result = null;
        JsonNode last = null;
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline && (last == null || last.path("position").get(0).asDouble() < 30)) {
            JsonNode m = a.messages.poll(100, TimeUnit.MILLISECONDS);
            if (m == null) continue;
            if (m.path("t").asString().equals("msg")) {
                result = m.path("text").asString();
                assertThat(System.nanoTime() - start).isGreaterThan(TimeUnit.SECONDS.toNanos(2));
            }
            for (JsonNode part : m.path("parts")) {
                if (!part.path("id").asString().equals(partId)) continue;
                last = part;
                xs.add(part.path("position").get(0).asDouble());
            }
        }

        assertThat(result).isEqualTo("true true 30 7.3 0");
        assertThat(last.path("position").valueStream().map(JsonNode::asDouble)).containsExactly(30.0, 7.3, 0.0);
        assertThat(last.path("color").asString()).isEqualTo("#000000");
        assertThat(xs).isSorted();
        assertThat(xs.stream().filter(x -> x > 20 && x < 30).distinct().count()).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("천천히 옮기기: 다시 부르거나 position 을 바꾸거나 블록을 지우면 앞의 이동은 false 로 끝난다")
    void moveToInterrupted() throws Exception {
        long id = publishScript("""
                const wait = (sec) => new Promise((resolve) => after(sec, resolve));
                players.onJoin(async (player) => {
                  const part = workspace.create({ position: [0, 5, 0] });
                  const first = part.moveTo([600, 5, 0], 600);
                  await wait(0.3);
                  const [x] = part.position;
                  const second = part.moveTo([-600, 5, 0], 600);
                  player.message(await first + ' ' + (x > 0) + ' ' + (part.position[0] === x));
                  await wait(0.3);
                  const [back] = part.position;
                  part.position = [1, 2, 3];
                  player.message(await second + ' ' + (back < x));
                  await wait(0.3);
                  const third = part.moveTo([0, 50, 0], 600);
                  player.message(part.position.join(' ')); // 움직이는 동안에는 서버가 아는 자리가 나온다
                  part.destroy();
                  player.message(await third + ' ' + part.alive);
                });
                """);
        Client a = join(id, "하준");
        assertThat(a.nextText()).isEqualTo("false true true");
        assertThat(a.nextText()).isEqualTo("false true");
        assertThat(a.nextText()).isEqualTo("1 2 3");
        assertThat(a.nextText()).isEqualTo("false false");
    }

    @Test
    @DisplayName("천천히 옮기기: 비공개 방이 비어 있는 동안에도 시간이 흘러, 도착할 시간이 지나 다시 들어오면 바로 도착한다")
    void moveToWhileRoomIsEmpty() throws Exception {
        long id = publishScript("""
                let part;
                players.onJoin(async (player) => {
                  if (part) return;
                  part = workspace.create({ name: '문', position: [0, 5, 0] });
                  const moving = part.moveTo([10, 5, 0], 1.5);
                  player.message('출발');
                  const arrived = await moving;
                  for (const p of players.all()) p.message([arrived, ...part.position].join(' '));
                });
                """);
        privateRoomGrace(3000); // tearDown 이 방이 닫히길 5초까지 기다린다
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(id, owner.getId());
        Client before = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "하준", id, false, room.roomId(), true));
        assertThat(before.nextText()).isEqualTo("출발");
        before.session.close();
        Thread.sleep(1700);

        Client after = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "하준", id, false, room.roomId(), true));
        JsonNode init = after.next("init");
        long joinedAt = System.nanoTime();
        JsonNode door = init.path("parts").valueStream()
                .filter(part -> part.path("name").asString().equals("문")).findFirst().orElseThrow();
        assertThat(door.path("position").get(0).asDouble()).isLessThan(10); // 비어 있는 동안 틱은 쉬었다
        assertThat(after.nextText()).isEqualTo("true 10 5 0");
        // 비어 있는 동안 시간이 멈췄다면 남은 1.5초쯤을 마저 움직인 뒤에 온다
        assertThat(System.nanoTime() - joinedAt).isLessThan(TimeUnit.SECONDS.toNanos(1));
    }

    @Test
    @DisplayName("천천히 옮기기: 2D 게임에서는 z를 정해도 0에 머물고, 움직여 온 블록에 닿으면 알린다")
    void moveToIn2d() throws Exception {
        long id = publishScript("""
                players.onJoin(async (player) => {
                  const [x, y] = player.position;
                  const part = workspace.create({ position: [x + 20, y, 0], size: [1, 1, 1], canCollide: false });
                  part.onTouched((p) => p.message('닿음'));
                  await part.moveTo([x, y, 7], 0.3);
                  player.message('z ' + part.position[2]);
                });
                """, "2d");
        Client a = join(id, "하준");
        assertThat(List.of(a.nextText(), a.nextText())).containsExactlyInAnyOrder("닿음", "z 0");
    }

    @Test
    @DisplayName("발판: 타고 있는 발판과 그 위의 자리를 다른 사람에게 전하고, 위치가 더 오지 않거나 틀린 값이면 전하지 않는다")
    void riding() throws Exception {
        long id = publishScript("workspace.create({ name: '발판', position: [0, 1, 0], size: [8, 1, 8] });");
        Client a = join(id, "하준");
        Client b = join(id, "서연");
        JsonNode init = a.next("init");
        String partId = init.path("parts").valueStream()
                .filter(part -> part.path("name").asString().equals("발판")).findFirst().get().path("id").asString();
        double[] pos = init.path("players").get(0).path("p").valueStream().mapToDouble(JsonNode::asDouble).toArray();
        double[] offset = {pos[0], pos[1] - 1, pos[2]};
        String me = init.path("you").asString();

        sendRiding(a, init, pos, Map.of("id", partId, "o", offset), 1);
        JsonNode on = b.nextPlayer(me, player -> player.path("r").asInt() == 1).path("on");
        assertThat(on.path("id").asString()).isEqualTo(partId);
        assertThat(on.path("o").valueStream().mapToDouble(JsonNode::asDouble).toArray()).containsExactly(offset, within(0.01));

        // 탭을 숨기면 위치가 더 오지 않는다. 계속 전하면 캐릭터는 멈췄는데 다른 사람 화면에서는 발판에 끌려간다
        b.nextPlayer(me, player -> !player.has("on"));

        List<Object> wrong = List.of(
                Map.of("id", "없는 발판", "o", offset),
                Map.of("id", partId, "o", new double[] {500, 0, 0}),
                Map.of("id", partId, "o", "글자"));
        for (int i = 0; i < wrong.size(); i++) {
            int yaw = i + 2; // 어느 메시지까지 반영됐는지 구분한다
            sendRiding(a, init, pos, wrong.get(i), yaw);
            assertThat(b.nextPlayer(me, player -> player.path("r").asInt() == yaw).has("on")).isFalse();
        }
    }

    private void sendRiding(Client client, JsonNode init, double[] pos, Object on, int yaw) throws Exception {
        client.send(Map.of("t", "pos", "n", init.path("n").asInt(), "p", pos, "r", yaw, "on", on));
    }

    @Test
    @DisplayName("블록 클릭: 스크립트가 클릭을 받는 블록만 화면에 알리고, 받지 않는 블록·먼 블록은 무시한다")
    void clickPart() throws Exception {
        long id = publishScript("""
                const add = (name, x) => {
                  const part = workspace.create({ name, position: [x, 2, 0], size: [2, 2, 2] });
                  part.onClicked((player, clicked) => player.message(clicked.name + ' ' + part.id));
                };
                add('가까움', 5);
                add('멂', 200);
                workspace.create({ name: '안 받음', position: [8, 2, 0], size: [2, 2, 2] });
                players.onChat(() => add('나중', 10));
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        Map<String, String> ids = new HashMap<>();
        for (JsonNode part : init.path("parts")) ids.put(part.path("name").asString(), part.path("id").asString());
        String near = ids.get("가까움"), far = ids.get("멂");
        assertThat(init.path("clickable")).extracting(JsonNode::asString).containsExactly(near, far);

        a.send(Map.of("t", "click", "id", ids.get("안 받음")));
        a.send(Map.of("t", "click", "id", far));
        a.send(Map.of("t", "click", "id", "없는 블록"));
        a.send(Map.of("t", "click", "id", near));
        assertThat(a.nextText()).isEqualTo("가까움 " + near);

        // 플레이하는 중에 새로 받게 된 블록은 tick 으로 알린다
        a.send(Map.of("t", "chat", "text", "추가"));
        // 첫 틱보다 먼저 들어왔으면 init 으로 받은 블록이 틱에 한 번 더 온다. 새 블록과 같은 틱에 올 수도 있다
        String later = null;
        while (later == null) {
            for (JsonNode part : a.next("tick").path("clickable")) {
                if (!List.of(near, far).contains(part.asString())) later = part.asString();
            }
        }
        Thread.sleep(Room.CLICK_MIN_INTERVAL_MS + 50);
        a.send(Map.of("t", "click", "id", later));
        assertThat(a.nextText()).isEqualTo("나중 " + later);

        // 다시 연결한 화면은 목록을 처음부터 새로 받는다. 플레이하는 중에 늘어난 블록도 들어 있어야 한다
        assertThat(join(id, "하준").next("init").path("clickable")).extracting(JsonNode::asString).containsExactly(near, far, later);
    }

    @Test
    @DisplayName("블록 클릭: 거리는 32에 여유 3까지만 받고, 지운 블록은 무시하고 다시 들어온 화면에도 알리지 않는다")
    void clickDistanceAndDestroyedPart() throws Exception {
        long id = publishScript("""
                let near;
                players.onJoin((player) => {
                  if (near) return;
                  const [x, y, z] = player.position;
                  const add = (name, distance) => {
                    const part = workspace.create({ name, position: [x + distance + 1, y, z], size: [2, 2, 2] });
                    part.onClicked((p, clicked) => p.message(clicked.name));
                    return part;
                  };
                  near = add('안쪽', 34.9);
                  add('바깥쪽', 35.1);
                });
                players.onChat((player) => { near.destroy(); player.message('지움'); });
                """);
        Client a = join(id, "하준");
        JsonNode tick;
        do tick = a.next("tick"); while (!tick.has("clickable"));
        String near = tick.path("clickable").get(0).asString(), far = tick.path("clickable").get(1).asString();

        a.send(Map.of("t", "click", "id", far)); // 받아들였으면 '바깥쪽'이 먼저 온다
        a.send(Map.of("t", "click", "id", near));
        assertThat(a.nextText()).isEqualTo("안쪽");

        a.send(Map.of("t", "chat", "text", "지우기"));
        assertThat(a.nextText()).isEqualTo("지움");
        Thread.sleep(Room.CLICK_MIN_INTERVAL_MS + 50);
        a.send(Map.of("t", "click", "id", near));
        assertThat(join(id, "하준").next("init").path("clickable")).extracting(JsonNode::asString).containsExactly(far);
    }

    @Test
    @DisplayName("느린 스크립트가 도는 동안 밀린 클릭은 여러 명이 눌러도 이어서 실행하지 않는다")
    void clickWhileScriptIsSlow() throws Exception {
        long id = publishScript("""
                let count = 0;
                const long = 'a'.repeat(1000000); // 빈 반복은 문장 수 제한에 걸리므로 긴 글자를 찾으며 시간을 보낸다
                const button = workspace.create({ name: '버튼', position: [5, 2, 0], size: [2, 2, 2] });
                button.onClicked(() => {
                  count++;
                  const end = Date.now() + 200;
                  while (Date.now() < end) long.indexOf('b');
                });
                players.onChat((player) => player.message('클릭 ' + count));
                """);
        Client a = join(id, "하준");
        String button = a.next("init").path("clickable").get(0).asString();

        Client b = join(id, "서연");
        b.next("init");

        for (int i = 0; i < 5; i++) for (Client client : List.of(a, b)) client.send(Map.of("t", "click", "id", button));
        // 자기 클릭을 모두 처리한 뒤에 실행된다
        for (Client client : List.of(a, b)) client.send(Map.of("t", "chat", "text", "몇 번?"));

        for (Client client : List.of(a, b)) assertThat(client.nextText()).isEqualTo("클릭 1");
    }

    @Test
    @DisplayName("키 입력: 스크립트가 받는 키만 화면에 알리고, 받지 않는 키와 너무 잦은 입력은 무시한다")
    void pressKey() throws Exception {
        long id = publishScript("""
                const listen = (key) => players.onKey(key, (player) => player.message(key));
                listen('E');
                listen('1');
                players.onChat((player) => { listen('F'); player.message('추가'); });
                """);
        Client a = join(id, "하준");
        assertThat(a.next("init").path("keys")).extracting(JsonNode::asString).containsExactly("E", "1");

        // 받지 않는 키는 무시하고, 곧바로 다시 누른 같은 키는 한 번만 받는다
        for (String key : List.of("F", "e", "", "E", "E")) a.send(Map.of("t", "key", "key", key));
        assertThat(a.nextText()).isEqualTo("E");
        a.pressAfterRest("1");
        assertThat(a.nextText()).isEqualTo("1");
        a.send(Map.of("t", "chat", "text", "추가"));
        assertThat(a.nextText()).isEqualTo("추가");

        // 플레이하는 중에 새로 받게 된 키는 tick 으로 알린다. 첫 틱에는 init 으로 받은 키가 한 번 더 올 수 있다
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        boolean added = false;
        while (!added) {
            assertThat(System.nanoTime()).as("tick 으로 F 가 와야 한다").isLessThan(deadline);
            for (JsonNode key : a.next("tick").path("keys")) added |= key.asString().equals("F");
        }
        a.pressAfterRest("F");
        assertThat(a.nextText()).isEqualTo("F");
        a.pressAfterRest("E");
        assertThat(a.nextText()).isEqualTo("E");

        assertThat(join(id, "서연").next("init").path("keys")).extracting(JsonNode::asString).containsExactly("E", "1", "F");
    }

    @Test
    @DisplayName("키 설명: 적은 키만 등록한 순서대로 알리고, 플레이하는 중에 바뀌면 tick 과 나중에 들어온 사람의 init 에 담는다")
    void keyLabels() throws Exception {
        long id = publishScript("""
                const noop = () => {};
                players.onKey('E', noop, '  문\\n\\t  열기 ');
                players.onKey('E', noop);
                players.onKey('F', noop);
                players.onKey('G', noop, ' \\n ');
                players.onKey('1', noop, '가'.repeat(19) + '🍎');
                let error = '';
                try { players.onKey('H', noop, 1); } catch (e) { error = e.name; }
                players.onChat((player) => {
                  players.onKey('F', noop, '줍기');
                  players.onKey('E', noop, '문 닫기');
                  player.message(error);
                });
                """);
        Client a = join(id, "하준");
        JsonNode init = a.next("init");
        assertThat(keyLabels(init)).containsExactly("E 문 열기", "1 " + "가".repeat(19));
        assertThat(init.path("keys")).extracting(JsonNode::asString).containsExactly("E", "F", "G", "1");

        a.send(Map.of("t", "chat", "text", "바꾸기"));
        assertThat(a.nextText()).isEqualTo("TypeError");
        List<String> changed = List.of("E 문 닫기", "F 줍기", "1 " + "가".repeat(19));
        // 바뀐 것은 다음 틱에 한 번만 온다
        assertThat(keyLabels(a.nextKeyLabels())).isEqualTo(changed);
        assertThat(a.next("tick").has("keyLabels")).isFalse();

        assertThat(keyLabels(join(id, "서연").next("init"))).isEqualTo(changed);
    }

    private static List<String> keyLabels(JsonNode message) {
        List<String> labels = new ArrayList<>();
        for (JsonNode k : message.path("keyLabels")) labels.add(k.path("key").asString() + " " + k.path("label").asString());
        return labels;
    }

    @Test
    @DisplayName("setKeyLabel: 함수를 더 쌓지 않고 설명만 바꾸고, 빈 글자면 지운다. 받지 않는 키면 오류다")
    void setKeyLabel() throws Exception {
        long id = publishScript("""
                let isOpen = false;
                players.onKey('E', (player) => {
                  isOpen = !isOpen;
                  players.setKeyLabel('e', isOpen ? '문 닫기' : '');
                  player.message(isOpen ? '열림' : '닫힘');
                }, '문 열기');
                players.onChat((player) => {
                  const errors = [['F', '줍기'], [1, '줍기'], ['E', 1], ['E']].map((args) => {
                    try { players.setKeyLabel(...args); return '통과'; } catch (e) { return e.name; }
                  });
                  player.message(errors.join());
                });
                """);
        Client a = join(id, "하준");
        assertThat(keyLabels(a.next("init"))).containsExactly("E 문 열기");

        a.send(Map.of("t", "key", "key", "E"));
        assertThat(a.nextText()).isEqualTo("열림");
        assertThat(keyLabels(a.nextKeyLabels())).containsExactly("E 문 닫기");

        a.pressAfterRest("E");
        assertThat(a.nextText()).isEqualTo("닫힘"); // 함수가 쌓였다면 "열림"이 먼저 온다
        assertThat(keyLabels(a.nextKeyLabels())).isEmpty();
        assertThat(keyLabels(join(id, "서연").next("init"))).isEmpty();

        a.chat("오류");
        assertThat(a.nextText()).isEqualTo("TypeError,TypeError,TypeError,TypeError");
    }

    @Test
    @DisplayName("player.setKeyLabel: 그 사람의 설명만 바꾸거나 숨기고, null 이면 모두의 설명으로 돌아간다. 같은 값을 매 틱 정해도 다시 보내지 않는다")
    void playerKeyLabel() throws Exception {
        long id = publishScript("""
                const noop = () => {};
                players.onKey('F', noop);
                players.onKey('E', noop, '문 열기');
                players.onJoin((player) => {
                  if (player.name !== '하준') return;
                  player.setKeyLabel('e', '');
                  player.setKeyLabel('F', ' 줍기\\n' + '가'.repeat(30));
                });
                every(0.05, () => {
                  for (const player of players.all()) if (player.name === '하준') {
                    player.setKeyLabel('F', '잠깐');
                    player.setKeyLabel('F', '줍기 ' + '가'.repeat(30));
                  }
                });
                players.onChat((player, text) => {
                  if (text === '모두') players.setKeyLabel('E', '문 닫기');
                  if (text === '되돌리기') player.setKeyLabel('E', null);
                  if (text === '오류') player.message([['G', '줍기'], ['E', 1], ['E']].map((args) => {
                    try { player.setKeyLabel(...args); return '통과'; } catch (e) { return e.name; }
                  }).join());
                });
                """);
        String pick = "F 줍기 " + "가".repeat(17);
        Client a = join(id, "하준");
        assertThat(keyLabels(a.next("init"))).containsExactly("E 문 열기"); // onJoin 은 init 을 보낸 뒤에 실행된다
        assertThat(keyLabels(a.nextKeyLabels())).containsExactly(pick);
        Client b = join(id, "서연");
        assertThat(keyLabels(b.next("init"))).containsExactly("E 문 열기");

        a.chat("모두");
        assertThat(keyLabels(b.nextKeyLabels())).containsExactly("E 문 닫기");
        a.chat("되돌리기");
        // 그사이 모두의 설명이 바뀌고 매 틱 같은 값을 정했어도, 다음에 오는 것은 되돌린 뒤의 설명이다
        assertThat(keyLabels(a.nextKeyLabels())).containsExactly(pick, "E 문 닫기");

        a.chat("오류");
        assertThat(a.nextText()).isEqualTo("TypeError,TypeError,TypeError");
        assertThat(b.received).filteredOn(m -> m.contains("\"keyLabels\"")).hasSize(2); // init 과 "모두"
    }

    @Test
    @DisplayName("player.setKeyLabel: 한꺼번에 서로 다르게 바꿔도 각자 자기 것만 받고, 나갔다 들어오면 모두의 설명으로 돌아간다")
    void playerKeyLabelsAtOnce() throws Exception {
        long id = publishScript("""
                players.onKey('E', () => {}, '문 열기');
                players.onChat(() => { for (const player of players.all()) player.setKeyLabel('E', player.name); });
                """);
        Client a = join(id, "하준");
        a.next("init");
        Client b = join(id, "서연");
        b.next("init");

        a.chat("바꾸기");
        assertThat(keyLabels(a.nextKeyLabels())).containsExactly("E 하준");
        assertThat(keyLabels(b.nextKeyLabels())).containsExactly("E 서연");

        b.session.close();
        a.next("leave");
        assertThat(keyLabels(join(id, "서연").next("init"))).containsExactly("E 문 열기");
    }

    @Test
    @DisplayName("player.setKeyLabel: 문에 닿은 채 나가도 onTouchEnded 에서 오류 없이 지나가고, 남은 사람의 설명은 그대로다")
    void playerKeyLabelOnLeave() throws Exception {
        long id = publishScript("""
                players.onKey('E', () => {});
                let door;
                players.onJoin((player) => {
                  if (door) return;
                  door = workspace.create({ position: player.position, size: [1, 1, 1], canCollide: false });
                  door.onTouched((p) => p.setKeyLabel('E', '문 열기'));
                  door.onTouchEnded((p) => {
                    p.setKeyLabel('E', '');
                    broadcast('숨김 ' + p.name);
                  });
                });
                """);
        Client a = join(id, "하준");
        assertThat(keyLabels(a.next("init"))).isEmpty();
        assertThat(keyLabels(a.nextKeyLabels())).containsExactly("E 문 열기");
        Client b = join(id, "서연");
        assertThat(keyLabels(b.nextKeyLabels())).containsExactly("E 문 열기");

        b.session.close();
        assertThat(a.nextText()).isEqualTo("숨김 서연");
        a.next("tick");
        a.next("tick"); // 키 안내는 모두에게 가는 tick 바로 뒤에 따로 오므로 한 번 더 기다린다
        assertThat(a.received).filteredOn(m -> m.contains("\"keyLabels\"")).hasSize(2); // init 과 문에 닿았을 때
    }

    @Test
    @DisplayName("느린 스크립트가 도는 동안 밀린 클릭과 키는 번갈아 보내도 이어서 실행하지 않는다")
    void keyAndClickWhileScriptIsSlow() throws Exception {
        long id = publishScript("""
                let count = 0;
                const long = 'a'.repeat(1000000); // 빈 반복은 문장 수 제한에 걸리므로 긴 글자를 찾으며 시간을 보낸다
                const slow = () => {
                  count++;
                  const end = Date.now() + 200;
                  while (Date.now() < end) long.indexOf('b');
                };
                const button = workspace.create({ name: '버튼', position: [5, 2, 0], size: [2, 2, 2] });
                button.onClicked(slow);
                for (const key of ['E', 'F']) players.onKey(key, slow);
                players.onChat((player) => player.message('실행 ' + count));
                """);
        Client a = join(id, "하준");
        String button = a.next("init").path("clickable").get(0).asString();

        for (int i = 0; i < 3; i++) {
            for (String key : List.of("E", "F")) a.send(Map.of("t", "key", "key", key));
            a.send(Map.of("t", "click", "id", button));
        }
        a.send(Map.of("t", "chat", "text", "몇 번?")); // 위의 입력을 모두 처리한 뒤에 실행된다
        assertThat(a.nextText()).isEqualTo("실행 1");
    }

    @Test
    @DisplayName("느린 스크립트가 도는 동안 밀린 채팅은 이어서 실행하지 않고, 끝나고 0.3초가 지난 채팅은 받는다")
    void chatWhileScriptIsSlow() throws Exception {
        long id = publishScript("""
                let count = 0;
                const long = 'a'.repeat(1000000); // 빈 반복은 문장 수 제한에 걸리므로 긴 글자를 찾으며 시간을 보낸다
                const button = workspace.create({ name: '버튼', position: [5, 2, 0], size: [2, 2, 2] });
                players.onChat(() => {
                  count++;
                  const end = Date.now() + 500;
                  while (Date.now() < end) long.indexOf('b');
                });
                button.onClicked((player) => player.message('채팅 ' + count));
                """);
        Client a = join(id, "하준");
        String button = a.next("init").path("clickable").get(0).asString();

        for (int i = 0; i < 3; i++) a.send(Map.of("t", "chat", "text", "도배"));
        a.send(Map.of("t", "click", "id", button)); // 채팅을 모두 처리한 뒤에 실행된다
        assertThat(a.nextText()).isEqualTo("채팅 1");

        a.chat("다시");
        a.send(Map.of("t", "click", "id", button));
        assertThat(a.nextText()).isEqualTo("채팅 2");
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

    /** 이 테스트의 게임에서 저장소 범위(scope)별로 open·close가 불린 횟수 */
    long scopeCalls(String method, DataStoreScope scope) {
        return mockingDetails(dataStoreService).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals(method))
                .filter(i -> Long.valueOf(gameId).equals(i.getArguments()[0]))
                .filter(i -> scope.equals(i.getArguments()[1]))
                .count();
    }

    long calls(String method, long gameId) {
        return mockingDetails(dataStoreService).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals(method))
                .filter(i -> Long.valueOf(gameId).equals(i.getArguments()[0]))
                .count();
    }

    @Test
    @DisplayName("방 인원이 차면 다음 사람은 새 방에 들어가고, 방끼리 서로 보이지 않는다")
    void t13() throws Exception {
        setMaxPlayers(2);
        Client a = join(gameId, "하준");
        a.next("init");
        Client b = join(gameId, "민재");
        b.next("init");

        Client c = join(gameId, "서연");
        JsonNode initC = c.next("init");

        assertThat(initC.path("players").size()).isEqualTo(1); // 앞의 두 사람이 없는 새 방
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);
        assertThat(roomManager.playerCount(gameId)).isEqualTo(3);

        // 새 방의 채팅은 앞 방에 가지 않는다. 두 방은 다른 스레드라 순서가 보장되지 않으므로,
        // c가 자기 채팅을 받은 것까지 확인한 뒤 잠깐 기다려 b에게 그 채팅이 오지 않았는지 본다
        c.chat("다른 방");
        assertThat(c.next("chat").path("text").asString()).isEqualTo("다른 방");
        a.chat("같은 방");
        assertThat(b.next("chat").path("text").asString()).isEqualTo("같은 방");
        Thread.sleep(300);
        assertThat(b.messages).noneMatch(m -> "chat".equals(m.path("t").asString()) && "다른 방".equals(m.path("text").asString()));
    }

    @Test
    @DisplayName("빈자리가 있는 방이 여러 개면 가장 많이 찬 방에 들어간다")
    void t14() throws Exception {
        setMaxPlayers(2);
        Client a = join(gameId, "하준");
        a.next("init");
        Client b = join(gameId, "민재");
        b.next("init");
        Client c = join(gameId, "서연");
        c.next("init");

        // 첫 방에서 한 명이 나가 두 방 모두 1명이 된다. 다음 사람은 둘 중 한 방에 들어가 방이 3개가 되지 않는다
        b.session.close();
        waitUntil(() -> roomManager.playerCount(gameId) == 2);
        Client d = join(gameId, "지우");
        assertThat(d.next("init").path("players").size()).isEqualTo(2);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);
        assertThat(roomManager.seatsByRoom(gameId)).containsExactlyInAnyOrder(2, 1);
    }

    @Test
    @DisplayName("한 방이 비어 닫혀도 같은 게임의 다른 방은 계속된다")
    void t15() throws Exception {
        setMaxPlayers(1);
        Client a = join(gameId, "하준");
        a.next("init");
        Client b = join(gameId, "민재");
        b.next("init");
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);

        a.session.close();
        waitUntil(() -> roomManager.roomCount(gameId) == 1);

        b.chat("아직 있어요");
        assertThat(b.next("chat").path("text").asString()).isEqualTo("아직 있어요");
    }

    @Test
    @DisplayName("여러 명이 동시에 들어와도 어느 방도 인원 상한을 넘지 않고, 모두 나가면 저장소를 연 횟수만큼 돌려준다")
    void t16() throws Exception {
        setMaxPlayers(2);
        // 공용 스레드 풀은 코어 수에 따라 동시에 도는 수가 줄어든다. 전용 스레드 7개를 두고 한꺼번에 출발시킨다
        ExecutorService pool = Executors.newFixedThreadPool(7);
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<Client>> joins = new ArrayList<>();
        try {
            for (int i = 0; i < 7; i++) {
                int n = i;
                joins.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                        return join(gameId, "p" + n);
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, pool));
            }
            start.countDown();
            for (CompletableFuture<Client> join : joins) join.get(5, TimeUnit.SECONDS).next("init");
        } finally {
            pool.shutdown();
        }

        assertThat(roomManager.playerCount(gameId)).isEqualTo(7);
        assertThat(roomManager.seatsByRoom(gameId)).allMatch(seats -> seats <= 2);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(4);

        for (CompletableFuture<Client> join : joins) join.get().session.close();
        waitUntil(() -> roomManager.roomCount(gameId) == 0);
        waitUntil(() -> calls("close") == calls("open"));
    }

    @Test
    @DisplayName("들어오자마자 연결을 끊어도 잡아 둔 자리를 돌려주고, 빈 방은 닫힌다")
    void t17() throws Exception {
        setMaxPlayers(2);
        for (int i = 0; i < 5; i++) join(gameId, "p" + i).session.close();

        waitUntil(() -> roomManager.playerCount(gameId) == 0);
        waitUntil(() -> roomManager.roomCount(gameId) == 0);

        // 자리가 남아 있으면 방이 꽉 찬 것으로 남는다. 새로 들어온 사람은 혼자 새 방에 있어야 한다
        Client a = join(gameId, "하준");
        assertThat(a.next("init").path("players").size()).isEqualTo(1);
        assertThat(roomManager.seatsByRoom(gameId)).containsExactly(1);
    }

    @Test
    @DisplayName("한 번 쓴 입장권으로는 다시 들어올 수 없다")
    void t31() throws Exception {
        String ticket = playTicketService.issue(owner.getId(), "하준", gameId, false);

        connect("/ws/play?ticket=" + ticket).next("init");
        assertThat(connect("/ws/play?ticket=" + ticket).closed()).isEqualTo(PlaySocketHandler.TICKET_INVALID);
        assertThat(roomManager.playerCount(gameId)).isEqualTo(1);
    }

    @Test
    @DisplayName("30초가 지난 입장권으로는 들어올 수 없다")
    void t32() throws Exception {
        String ticket = playTicketService.issue(owner.getId(), "하준", gameId, false);
        long issuedAt = System.currentTimeMillis();
        playTicketService.clock = () -> issuedAt + PlayTicketService.TTL_MILLIS + 1000;
        try {
            assertThat(connect("/ws/play?ticket=" + ticket).closed()).isEqualTo(PlaySocketHandler.TICKET_INVALID);
        } finally {
            playTicketService.clock = System::currentTimeMillis;
        }
    }

    @Test
    @DisplayName("주소의 game·draft·name 을 바꿔도 입장권에 담긴 게임·닉네임으로만 들어간다")
    void t33() throws Exception {
        String ticket = playTicketService.issue(owner.getId(), "하준", gameId, false);
        Client a = connect("/ws/play?ticket=" + ticket + "&game=999999&draft=1&name=해커");

        JsonNode init = a.next("init");
        assertThat(init.path("title").asString()).isEqualTo("방 테스트");
        assertThat(init.path("draft").asBoolean()).isFalse();
        assertThat(init.path("players").get(0).path("name").asString()).isEqualTo("하준");
    }

    @Test
    @DisplayName("프론트 주소가 아닌 곳(Origin)에서 오는 연결은 입장권이 있어도 받지 않는다")
    void t34() {
        String ticket = playTicketService.issue(owner.getId(), "하준", gameId, false);
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin("https://evil.example");

        assertThatThrownBy(() -> new StandardWebSocketClient()
                .execute(new Client(), headers, URI.create("ws://localhost:" + port + "/ws/play?ticket=" + ticket))
                .get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class);
        assertThat(roomManager.roomCount()).isZero();
    }

    @Test
    @DisplayName("게임이 담기지 않은 입장권(DM 등 다른 연결용)으로는 게임 방에 들어올 수 없다")
    void t35() throws Exception {
        String ticket = playTicketService.issue(owner.getId(), "하준", null, false);

        assertThat(connect("/ws/play?ticket=" + ticket).closed()).isEqualTo(PlaySocketHandler.NOT_GAME_TICKET);
        assertThat(roomManager.roomCount()).isZero();
    }

    @Test
    @DisplayName("테스트 플레이 방이 열린 채 초안을 저장하면, 다음 입장부터 저장한 초안으로 새 방이 열린다")
    void t36() throws Exception {
        Client before = join(gameId, true, owner, "하준");
        assertThat(before.next("init").path("parts").size()).isEqualTo(2);

        Place place = Place.template("3d");
        Part wall = new Part();
        wall.id = "wall";
        wall.position = new double[]{5, 1, 5};
        wall.locked = true;
        place.parts.add(wall);
        gameAppService.saveDraft(owner, gameId, "방 테스트", "", List.of(), place, null);

        Client after = join(gameId, true, owner, "하준");
        JsonNode init = after.next("init");
        assertThat(init.path("parts").size()).isEqualTo(3);
        assertThat(init.path("parts").get(2).has("locked")).isFalse(); // 에디터에서만 쓰는 값은 보내지 않는다
        assertThat(init.path("players").size()).isEqualTo(1); // 저장 전 초안 방과 따로다
        assertThat(roomManager.roomCount()).isEqualTo(2);

        before.session.close();
        waitUntil(() -> roomManager.roomCount() == 1); // 옛 초안 방은 비면 닫힌다
    }

    @Test
    @DisplayName("운영자가 비공개로 바꿔도 게임 주인의 테스트 플레이 방은 닫히지 않고, 새로 들어갈 수도 있다")
    void t37() throws Exception {
        Client live = join(gameId, "서연");
        Client a = join(gameId, true, owner, "하준");
        live.next("init");
        a.next("init");

        gameAppService.hide(gameId);

        assertThat(live.closed()).isEqualTo(RoomManager.GAME_HIDDEN); // 공개 방은 닫힌다
        a.messages.clear();
        a.next("tick"); // 초안 방은 계속 돈다
        assertThat(a.closeStatus).isNotDone();
        join(gameId, true, owner, "하준").next("init");
        assertThat(join(gameId, "서연").closed()).isEqualTo(PlaySocketHandler.GAME_NOT_FOUND);
    }

    @Test
    @DisplayName("테스트 플레이 방에서는 스크립트가 시작할 때 남긴 print와 오류를 첫 사람이 들어온 뒤에 받는다")
    void t38() throws Exception {
        Place place = Place.template("3d");
        place.script = "print('시작'); players.onChat((p) => { print('채팅'); p.message('끝'); }); 없는함수();";
        long id = gameAppService.create(owner, "시작 오류", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);

        Client a = join(id, true, owner, "하준");
        a.next("init");
        assertThat(a.next("log").path("text").asString()).isEqualTo("시작");
        JsonNode error = a.next("log");
        assertThat(error.path("level").asString()).isEqualTo("error");
        assertThat(error.path("text").asString()).contains("없는함수");

        // 나중에 들어온 사람에게 또 보내지 않는다
        Client b = join(id, true, owner, "민재");
        assertThat(typesBefore("chat", b)).doesNotContain("log");
        assertThat(b.next("log").path("text").asString()).isEqualTo("채팅");

        // 공개 방에는 시작할 때 것도, 플레이하는 중의 것도 보내지 않는다. 만든 사람만 봐야 한다
        Client live = join(id, "서연");
        assertThat(typesBefore("msg", live)).doesNotContain("log");
    }

    @Test
    @DisplayName("print를 아주 많이 해도 그 뒤에 난 오류는 콘솔에 온다")
    void t39() throws Exception {
        Place place = Place.template("3d");
        place.script = """
                players.onChat(() => { for (let i = 0; i < 30; i++) print('채팅' + i); 없는함수(); });
                for (let i = 0; i < 60; i++) print('시작' + i);
                없는함수();
                """;
        long id = gameAppService.create(owner, "로그 많은 방", "", place).getId();
        createdGameIds.add(id);

        Client a = join(id, true, owner, "하준");
        for (int i = 0; i < ScriptLog.MAX_EARLY_LOGS; i++) {
            assertThat(a.next("log").path("text").asString()).isEqualTo("시작" + i);
        }
        assertThat(a.next("log").path("level").asString()).isEqualTo("error");

        a.chat("안녕");
        for (int i = 0; i < ScriptLog.MAX_LOGS_PER_SEC; i++) {
            assertThat(a.next("log").path("text").asString()).isEqualTo("채팅" + i);
        }
        assertThat(a.next("log").path("level").asString()).isEqualTo("error");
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

    @Test
    @DisplayName("공개 방에 있는 회원은 친구 목록의 \"플레이 중인 게임\"으로 찾고, 테스트 플레이 방에 있거나 나간 회원은 찾지 않는다")
    void t41() throws Exception {
        Member other = memberService.findByUsername("user2").get();
        Client a = join(gameId, false, owner, "하준");
        Client b = join(gameId, true, other, "민재"); // 입장권을 직접 만들었으므로 주인이 아니어도 초안 방에 들어간다
        a.next("init");
        b.next("init");

        var playing = roomManager.findPlayingGames(List.of(owner.getId(), other.getId()));
        assertThat(playing).containsOnlyKeys(owner.getId());
        assertThat(playing.get(owner.getId()).gameAppId()).isEqualTo(gameId);
        assertThat(playing.get(owner.getId()).gameTitle()).isEqualTo("방 테스트");
        assertThat(playing.get(owner.getId()).roomId()).startsWith(gameId + ":v");

        a.session.close();
        waitUntil(() -> roomManager.findPlayingGames(List.of(owner.getId())).isEmpty());
    }

    @Test
    @DisplayName("공개 방에서 난 스크립트 오류는 주인만 보는 목록에 모이고, 플레이어에게는 보내지 않는다. 테스트 플레이 방의 오류와 print는 모으지 않는다")
    void publicScriptErrors() throws Exception {
        Place place = Place.template("3d");
        place.script = "print('시작');\nplayers.onChat((p, text) => { nope(); });";
        gameAppService.saveDraft(owner, gameId, "방 테스트", "", List.of(), place, null);
        gameAppService.publish(owner, gameId);

        Client draft = join(gameId, true, owner, "하준");
        assertThat(typesBefore("log", draft)).contains("init");
        draft.chat("안녕");

        Client live = join(gameId, "민재");
        live.next("init");
        live.chat("하나");
        live.next("chat"); // 오류 알림이 온다면 이 다음, 두 번째 채팅 전에 온다
        assertThat(typesBefore("chat", live)).doesNotContain("log");
        waitUntil(() -> !scriptErrorService.findAll(owner, gameId).isEmpty());

        var errors = scriptErrorService.findAll(owner, gameId);
        assertThat(errors).hasSize(1);
        assertThat(errors.getFirst().version()).isEqualTo(2);
        assertThat(errors.getFirst().message()).contains("nope").contains("(server.js:2)");
    }

    @Test
    @DisplayName("다른 회원이 공개 방에 들어오면 플레이로 세고, 주인의 플레이와 테스트 플레이, 바로 다시 들어온 것은 세지 않는다. 나간 때도 남긴다")
    void playCount() throws Exception {
        Member player = memberService.findByUsername("user2").get();
        Member last = memberService.findByUsername("user3").get();
        join(gameId, false, owner, "하준").next("init");
        join(gameId, true, player, "민재").next("init");
        join(gameId, false, player, "민재").next("init");
        join(gameId, false, player, "민재").next("init");
        Client lastClient = join(gameId, false, last, "서연");
        lastClient.next("init");

        // 들어온 순서대로 저장하므로, 마지막 사람이 보이면 앞의 것도 모두 처리됐다
        waitUntil(() -> playCountService.count(List.of(gameId)).get(gameId).players() == 2);
        assertThat(playCountService.count(List.of(gameId))).containsEntry(gameId, new PlayCount(gameId, 2, 2));

        LocalDateTime enteredAt = lastPlayedAt(last);
        lastClient.session.close();
        waitUntil(() -> lastPlayedAt(last).isAfter(enteredAt));
    }

    LocalDateTime lastPlayedAt(Member member) {
        return entityManager.createQuery("select p.lastPlayedAt from GamePlay p where p.gameAppId = :gameId and p.memberId = :memberId", LocalDateTime.class)
                .setParameter("gameId", gameId).setParameter("memberId", member.getId()).getSingleResult();
    }

    @Test
    @DisplayName("같이 하기 확인: 친구가 있는 이 게임의 공개 방만 OK이고, 친구가 없거나·다른 게임·없는 방·테스트 플레이 방이면 NO_FRIEND, 자리가 없으면 FULL")
    void t45() throws Exception {
        Member other = memberService.findByUsername("user2").get();
        join(gameId, "하준").next("init"); // user1(owner)이 공개 방에 있다
        join(gameId, true, other, "민재").next("init"); // user2는 테스트 플레이 방에 있다
        String roomId = roomManager.findPlayingGames(List.of(owner.getId())).get(owner.getId()).roomId();
        long otherGameId = createGame(true);

        assertThat(roomManager.checkFriendRoom(gameId, roomId, List.of(owner.getId()), 12)).isEqualTo(RoomManager.FriendRoomCheck.OK);
        assertThat(roomManager.checkFriendRoom(gameId, roomId, List.of(other.getId()), 12)).isEqualTo(RoomManager.FriendRoomCheck.NO_FRIEND);
        assertThat(roomManager.checkFriendRoom(otherGameId, roomId, List.of(owner.getId()), 12)).isEqualTo(RoomManager.FriendRoomCheck.NO_FRIEND);
        assertThat(roomManager.checkFriendRoom(gameId, gameId + ":v1:999999", List.of(owner.getId()), 12)).isEqualTo(RoomManager.FriendRoomCheck.NO_FRIEND);
        assertThat(roomManager.checkFriendRoom(gameId, roomId, List.of(owner.getId()), 1)).isEqualTo(RoomManager.FriendRoomCheck.FULL);

        // 테스트 플레이 방은 친구(user2)가 있어도 같이 하기로 들어갈 수 없다
        String draftRoomId = draftRoomKey(gameId);
        assertThat(roomManager.checkFriendRoom(gameId, draftRoomId, List.of(other.getId()), 12)).isEqualTo(RoomManager.FriendRoomCheck.NO_FRIEND);
    }

    @Test
    @DisplayName("같이 하기 입장권이면 빈자리를 고르지 않고 친구가 있는 그 방으로 들어간다")
    void t46() throws Exception {
        setMaxPlayers(3);
        Member friend = memberService.findByUsername("user2").get();
        Member third = memberService.findByUsername("user3").get();
        Client a = join(gameId, "하준");
        Client b = join(gameId, "하준2");
        Client c = join(gameId, "하준3");
        a.next("init");
        b.next("init");
        c.next("init"); // 첫 방이 꽉 찼다 (3명)
        Client d = join(gameId, false, third, "서연"); // 새 방이 열린다
        d.next("init");
        String thirdRoom = roomManager.findPlayingGames(List.of(third.getId())).get(third.getId()).roomId();
        b.session.close();
        // 첫 방 2명, 서연의 방 1명. 그냥 들어오면 더 많이 찬 첫 방에 들어간다
        waitUntil(() -> roomManager.seatsByRoom(gameId).stream().sorted().toList().equals(List.of(1, 2)));

        Client e = connect("/ws/play?ticket=" + playTicketService.issue(friend.getId(), "민재", gameId, false, thirdRoom));

        JsonNode init = e.next("init");
        assertThat(init.path("players").size()).isEqualTo(2); // 서연과 같은 방
        assertThat(roomManager.findPlayingGames(List.of(friend.getId())).get(friend.getId()).roomId()).isEqualTo(thirdRoom);
    }

    @Test
    @DisplayName("같이 하기 입장권을 받은 뒤 그 방이 꽉 찼거나 닫혔으면, 다른 방에 넣지 않고 이유를 알리며 닫는다")
    void t47() throws Exception {
        Member friend = memberService.findByUsername("user2").get();
        Member third = memberService.findByUsername("user3").get();
        Client a = join(gameId, "하준");
        a.next("init");
        String roomId = roomManager.findPlayingGames(List.of(owner.getId())).get(owner.getId()).roomId();
        String fullTicket = playTicketService.issue(friend.getId(), "민재", gameId, false, roomId);
        String goneTicket = playTicketService.issue(third.getId(), "서연", gameId, false, roomId);

        setMaxPlayers(1); // 입장권을 받은 뒤 방이 꽉 찬 것과 같다
        assertThat(connect("/ws/play?ticket=" + fullTicket).closed()).isEqualTo(PlaySocketHandler.ROOM_FULL);

        a.session.close(); // 친구가 나가 방이 닫힌다
        waitUntil(() -> roomManager.roomCount() == 0);
        assertThat(connect("/ws/play?ticket=" + goneTicket).closed()).isEqualTo(PlaySocketHandler.ROOM_GONE);
        assertThat(roomManager.roomCount()).isZero(); // 새 방을 열지도 않는다
    }

    @Test
    @DisplayName("비공개 방 만들기: 6자리 코드를 주고, 같은 회원이 같은 게임에 다시 만들면 같은 방을, 다른 회원에게는 새 방을 준다")
    void t48() {
        Member other = memberService.findByUsername("user2").get();
        privateRoomGrace(3000); // tearDown 이 방이 닫히길 5초까지 기다린다

        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());

        assertThat(room.code()).hasSize(RoomManager.ROOM_CODE_LENGTH);
        assertThat(room.code().chars().allMatch(c -> RoomManager.ROOM_CODE_CHARS.indexOf(c) >= 0)).isTrue();
        assertThat(room.roomId()).startsWith(gameId + ":v1:p");
        assertThat(roomManager.createPrivateRoom(gameId, owner.getId())).isEqualTo(room);
        RoomManager.PrivateRoom otherRoom = roomManager.createPrivateRoom(gameId, other.getId());
        assertThat(otherRoom.code()).isNotEqualTo(room.code());
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);

        // 코드는 대소문자를 가리지 않는다. 다른 게임의 코드나 없는 코드는 찾지 못한다
        assertThat(roomManager.checkPrivateRoom(gameId, room.code().toLowerCase(), 12))
                .isEqualTo(new RoomManager.PrivateRoomCheck(RoomManager.PrivateRoomCheck.Result.OK, room.roomId()));
        assertThat(roomManager.checkPrivateRoom(createGame(true), room.code(), 12).result())
                .isEqualTo(RoomManager.PrivateRoomCheck.Result.NOT_FOUND);
        assertThat(roomManager.checkPrivateRoom(gameId, "ZZZZZZ", 12).result()).isEqualTo(RoomManager.PrivateRoomCheck.Result.NOT_FOUND);
        // 발행 전 게임에는 만들 수 없다
        assertThatThrownBy(() -> roomManager.createPrivateRoom(createGame(false), owner.getId())).isInstanceOf(NoSuchElementException.class);
    }

    @Test
    @DisplayName("스크립트가 멈추면 방의 모두에게 알리고, 새로 온 사람은 다른 방에서 시작한다. 방을 고른 사람은 멈춘 방에 들어가 바로 안다")
    void scriptStopped() throws Exception {
        Place place = Place.template("3d");
        place.script = "players.onChat((p, text) => { while (text === '멈춰') {} p.message(text); });";
        long id = gameAppService.create(owner, "멈추는 방", "", place).getId();
        createdGameIds.add(id);
        gameAppService.publish(owner, id);
        Member guest = memberService.findByUsername("user2").get();
        Client a = join(id, false, guest, "민재");
        Client b = join(id, false, owner, "하준");
        for (Client client : List.of(a, b)) assertThat(client.next("init").path("scriptStopped").asBoolean()).isFalse();

        a.chat("멈춰");
        a.next("scriptStopped");
        b.next("scriptStopped");
        // 이유는 공개 방에 보내지 않는다. next 가 앞의 메시지를 꺼내므로 받은 것 전체에서 찾는다
        assertThat(a.received.toArray(String[]::new)).isNotEmpty().noneMatch(m -> mapper.readTree(m).path("t").asString().equals("log"));

        Client late = join(id, false, guest, "서연");
        JsonNode init = late.next("init");
        assertThat(init.path("scriptStopped").asBoolean()).isFalse();
        assertThat(init.path("players").size()).isEqualTo(1);
        late.chat("안녕");
        assertThat(late.next("msg").path("text").asString()).isEqualTo("안녕");

        // 비공개 방은 코드로 고른 방이라, 멈췄어도 그 방으로 간다
        privateRoomGrace(300);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(id, owner.getId());
        Client c = connect("/ws/play?ticket=" + playTicketService.issue(guest.getId(), "민재", id, false, room.roomId(), true));
        c.next("init");
        c.chat("멈춰");
        c.next("scriptStopped");
        Client d = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "하준", id, false, room.roomId(), true));
        assertThat(d.next("init").path("scriptStopped").asBoolean()).isTrue();

        // 만든 사람이 다시 만들면 사람이 남아 있어도 새 방을 준다. 멈춘 방의 사람은 내보내지 않는다
        RoomManager.PrivateRoom newRoom = roomManager.createPrivateRoom(id, owner.getId());
        assertThat(newRoom.roomId()).isNotEqualTo(room.roomId());
        assertThat(d.closeStatus).isNotDone();
        assertThat(roomManager.createPrivateRoom(id, owner.getId())).isEqualTo(newRoom);
    }

    @Test
    @DisplayName("입장할 때마다 멈추는 게임도 정해진 수까지만 새 방을 연다. 플레이하다 멈춘 방은 세지 않아 새로 온 사람은 늘 새 방에서 시작한다")
    void scriptStoppedAfterStart() throws Exception {
        int max = RoomManager.MAX_ROOMS_STOPPED_AT_FIRST_JOIN;
        long onJoin = publishScript("players.onJoin(() => { while (true) {} });");
        for (int i = 0; i < max; i++) join(onJoin, "p" + i).next("scriptStopped");
        assertThat(join(onJoin, "늦은 사람").next("init").path("scriptStopped").asBoolean()).isTrue();
        assertThat(roomManager.seatsByRoom(onJoin)).hasSize(max);

        long onChat = publishScript("players.onChat(() => { while (true) {} });");
        for (int i = 0; i < max; i++) {
            Client client = join(onChat, "p" + i);
            client.chat("멈춰");
            client.next("scriptStopped");
        }
        assertThat(join(onChat, "늦은 사람").next("init").path("scriptStopped").asBoolean()).isFalse();
        assertThat(roomManager.seatsByRoom(onChat)).hasSize(max + 1);
    }

    @Test
    @DisplayName("시작하자마자 멈추는 게임은 정해진 수까지만 새 방을 열고 그 뒤로는 멈춘 방에 넣는다. 비공개 방은 다시 만들면 앞의 빈 방을 닫는다")
    void scriptStoppedOnStart() throws Exception {
        long id = publishScript("while (true) {}");
        for (int i = 0; i < RoomManager.MAX_ROOMS_STOPPED_AT_FIRST_JOIN + 2; i++)
            assertThat(join(id, "p" + i).next("init").path("scriptStopped").asBoolean()).isTrue();
        assertThat(roomManager.seatsByRoom(id)).hasSize(RoomManager.MAX_ROOMS_STOPPED_AT_FIRST_JOIN);
        assertThat(roomManager.playerCount(id)).isEqualTo(RoomManager.MAX_ROOMS_STOPPED_AT_FIRST_JOIN + 2);

        privateRoomGrace(3000); // tearDown 이 방이 닫히길 5초까지 기다린다
        int before = roomManager.roomCount(id);
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            RoomManager.PrivateRoom room = roomManager.createPrivateRoom(id, owner.getId());
            codes.add(room.code());
            assertThat(roomManager.roomCount(id)).isEqualTo(before + 1); // 앞의 빈 방은 기다리지 않고 닫는다
            // 스크립트가 멈춘 뒤에 다시 만든다
            Client client = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "하준", id, false, room.roomId(), true));
            client.next("init");
            client.session.close();
            waitUntil(() -> roomManager.playerCount(id) == RoomManager.MAX_ROOMS_STOPPED_AT_FIRST_JOIN + 2);
        }
        assertThat(codes).hasSize(3);
    }

    @Test
    @DisplayName("비공개 방에는 방 코드 입장권으로만 들어간다. 빈자리 자동 배정, 같이 하기, 친구 목록의 플레이 중인 게임에는 나오지 않는다")
    void t49() throws Exception {
        Member student = memberService.findByUsername("user2").get();
        Member friend = memberService.findByUsername("user3").get();
        privateRoomGrace(3000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());

        Client a = connect("/ws/play?ticket=" + playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true));
        a.next("init");
        assertThat(roomManager.seatsByRoom(gameId)).containsExactly(1);

        // 그냥 들어오면 비공개 방에 빈자리가 있어도 새 공개 방이 열린다
        Client b = join(gameId, false, friend, "서연");
        assertThat(b.next("init").path("players").size()).isEqualTo(1);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);

        // 비공개 방에 있는 회원은 플레이 중인 게임으로 나오지 않고, 같이 하기로 그 방에 들어갈 수 없다
        assertThat(roomManager.findPlayingGames(List.of(student.getId()))).isEmpty();
        assertThat(roomManager.checkFriendRoom(gameId, room.roomId(), List.of(student.getId()), 12))
                .isEqualTo(RoomManager.FriendRoomCheck.NO_FRIEND);
        String friendTicket = playTicketService.issue(friend.getId(), "서연2", gameId, false, room.roomId());
        assertThat(connect("/ws/play?ticket=" + friendTicket).closed()).isEqualTo(PlaySocketHandler.ROOM_GONE);

        // 자리가 다 차면 FULL
        assertThat(roomManager.checkPrivateRoom(gameId, room.code(), 1).result()).isEqualTo(RoomManager.PrivateRoomCheck.Result.FULL);
    }

    @Test
    @DisplayName("비공개 방은 만든 사람이 나가도, 모두 나가도 바로 닫히지 않고, 아무도 없는 채로 정해진 시간이 지나야 닫힌다")
    void t50() throws Exception {
        Member student = memberService.findByUsername("user2").get();
        privateRoomGrace(1500);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());

        Client teacher = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        teacher.next("init");
        teacher.session.close();
        Thread.sleep(500);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1); // 아직 열려 있다

        // 잠깐 비었다가 같은 코드로 다시 들어오면 같은 방이다
        assertThat(roomManager.checkPrivateRoom(gameId, room.code(), 12).roomId()).isEqualTo(room.roomId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true));
        a.next("init");
        Thread.sleep(1700); // 사람이 있으면 시간이 지나도 닫히지 않는다
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);

        String lateTicket = playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true);
        a.session.close();
        waitUntil(() -> roomManager.roomCount() == 0);
        assertThat(roomManager.checkPrivateRoom(gameId, room.code(), 12).result()).isEqualTo(RoomManager.PrivateRoomCheck.Result.NOT_FOUND);
        // 닫힌 뒤에 온 입장권은 새 방을 열지 않고 이유를 알리며 닫는다
        assertThat(connect("/ws/play?ticket=" + lateTicket).closed()).isEqualTo(PlaySocketHandler.PRIVATE_ROOM_GONE);
        assertThat(roomManager.roomCount()).isZero();
        // 닫히면 같은 회원이 새 방을 만들 수 있다
        assertThat(roomManager.createPrivateRoom(gameId, owner.getId()).code()).isNotEqualTo(room.code());
    }

    @Test
    @DisplayName("아무도 들어오지 않은 비공개 방도 정해진 시간이 지나면 닫히고 저장소를 돌려준다")
    void t51() {
        privateRoomGrace(300);

        roomManager.createPrivateRoom(gameId, owner.getId());

        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);
        waitUntil(() -> roomManager.roomCount() == 0);
        waitUntil(() -> calls("close", gameId) == calls("open", gameId));
    }

    @Test
    @DisplayName("운영자가 게임을 비공개로 바꾸면 비공개 방도 사람이 있든 없든 바로 닫힌다")
    void t52() throws Exception {
        privateRoomGrace(60_000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        a.next("init");
        Member other = memberService.findByUsername("user2").get();
        roomManager.createPrivateRoom(gameId, other.getId()); // 아무도 없는 비공개 방

        gameAppService.hide(gameId);

        assertThat(a.closed()).isEqualTo(RoomManager.GAME_HIDDEN);
        // 비어 있던 방도 닫기 예약을 기다리지 않고 닫힌다
        waitUntil(() -> roomManager.roomCount() == 0);
        waitUntil(() -> calls("close", gameId) == calls("open", gameId));
    }

    @Test
    @DisplayName("방 코드 입장권을 받은 뒤 방이 꽉 차면 이유를 알리며 닫고, 방 코드 입장권으로는 공개 방에 들어갈 수 없다")
    void t53() throws Exception {
        Member student = memberService.findByUsername("user2").get();
        Member other = memberService.findByUsername("user3").get();
        privateRoomGrace(3000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        a.next("init");
        String lateTicket = playTicketService.issue(student.getId(), "민재", gameId, false, room.roomId(), true);

        setMaxPlayers(1); // 입장권을 받은 뒤 방이 꽉 찬 것과 같다
        assertThat(connect("/ws/play?ticket=" + lateTicket).closed()).isEqualTo(PlaySocketHandler.ROOM_FULL);

        setMaxPlayers(12);
        Client b = join(gameId, false, other, "서연"); // 공개 방
        b.next("init");
        String publicRoomId = roomManager.findPlayingGames(List.of(other.getId())).get(other.getId()).roomId();
        String wrongKind = playTicketService.issue(student.getId(), "민재", gameId, false, publicRoomId, true);
        assertThat(connect("/ws/play?ticket=" + wrongKind).closed()).isEqualTo(PlaySocketHandler.PRIVATE_ROOM_GONE);
        assertThat(roomManager.seatsByRoom(gameId)).containsExactlyInAnyOrder(1, 1);
    }

    @Test
    @DisplayName("공개 목록·상세의 플레이 인원은 공개 방(옛 버전 포함)의 회원만 겹치지 않게 세고, 테스트 플레이 방과 비공개 방은 세지 않는다. 나가면 줄어든다")
    void playingCount() throws Exception {
        privateRoomGrace(3000);
        long emptyGameId = createGame(true);
        Member member2 = memberService.findByUsername("user2").get();
        Member member3 = memberService.findByUsername("user3").get();
        join(gameId, false, member2, "민재").next("init");
        gameAppService.publish(owner, gameId);
        Client newVersion = join(gameId, false, member3, "서연");
        newVersion.next("init");
        join(gameId, false, member2, "민재").next("init"); // 다른 탭으로 새 버전 방에도 들어왔다
        join(gameId, true, owner, "주인").next("init");
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true)).next("init");
        assertThat(roomManager.roomCount()).isEqualTo(4);

        Map<Long, Integer> counts = new HashMap<>();
        for (JsonNode game : getData("/api/v1/game-apps").path("content"))
            counts.put(game.path("id").asLong(), game.path("playingCount").asInt(-1));
        assertThat(counts).containsEntry(gameId, 2).containsEntry(emptyGameId, 0);
        assertThat(getData("/api/v1/game-apps/" + gameId).path("playingCount").asInt(-1)).isEqualTo(2);

        newVersion.session.close();
        waitUntil(() -> roomManager.countPlaying(List.of(gameId)).get(gameId) == 1);
    }

    @Test
    @DisplayName("같은 회원이 비공개 방 만들기를 동시에 두 번 눌러도 방은 하나만 열리고, 남는 저장소는 돌려준다")
    void t54() throws Exception {
        privateRoomGrace(3000);
        // 두 요청이 모두 락 밖에서 저장소를 받아 온 뒤에 방을 열게 한다
        CountDownLatch bothPrepared = new CountDownLatch(2);
        doAnswer(open -> {
            bothPrepared.countDown();
            bothPrepared.await(5, TimeUnit.SECONDS);
            return open.callRealMethod();
        }).when(dataStoreService).open(eq(gameId), any());

        CompletableFuture<RoomManager.PrivateRoom> first = CompletableFuture.supplyAsync(() -> roomManager.createPrivateRoom(gameId, owner.getId()));
        CompletableFuture<RoomManager.PrivateRoom> second = CompletableFuture.supplyAsync(() -> roomManager.createPrivateRoom(gameId, owner.getId()));

        assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(second.get(5, TimeUnit.SECONDS));
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);
        assertThat(calls("open")).isEqualTo(2);
        assertThat(calls("close")).isEqualTo(1); // 늦게 온 요청이 받아 온 저장소
    }

    @Test
    @DisplayName("게임을 다시 발행한 뒤 비공개 방을 만들면, 옛 방이 비어 있으면 새 버전의 방을 연다. 옛 버전 방은 그대로 두었다가 닫힌다")
    void t55() throws Exception {
        privateRoomGrace(1500);
        RoomManager.PrivateRoom oldRoom = roomManager.createPrivateRoom(gameId, owner.getId());

        gameAppService.saveDraft(owner, gameId, "방 테스트", "", List.of(), Place.template("3d"), null);
        gameAppService.publish(owner, gameId);
        RoomManager.PrivateRoom newRoom = roomManager.createPrivateRoom(gameId, owner.getId());

        assertThat(oldRoom.roomId()).startsWith(gameId + ":v1:p");
        assertThat(newRoom.roomId()).startsWith(gameId + ":v2:p");
        assertThat(newRoom.code()).isNotEqualTo(oldRoom.code());
        assertThat(roomManager.createPrivateRoom(gameId, owner.getId())).isEqualTo(newRoom);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(2);
        waitUntil(() -> roomManager.roomCount() == 0); // 아무도 없으므로 둘 다 닫힌다
    }

    @Test
    @DisplayName("수업 중(사람이 있는 비공개 방)에 게임을 다시 발행해도, 다시 만들면 같은 방과 코드를 준다")
    void t56() throws Exception {
        privateRoomGrace(3000);
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameId, owner.getId());
        Client a = connect("/ws/play?ticket=" + playTicketService.issue(owner.getId(), "선생님", gameId, false, room.roomId(), true));
        a.next("init");

        gameAppService.saveDraft(owner, gameId, "방 테스트", "", List.of(), Place.template("3d"), null);
        gameAppService.publish(owner, gameId);

        assertThat(roomManager.createPrivateRoom(gameId, owner.getId())).isEqualTo(room);
        assertThat(roomManager.roomCount(gameId)).isEqualTo(1);
    }

    @Test
    @DisplayName("신호 없이 끊긴 사람은 방에서 내보내고 onLeave 도 실행한다. 아무것도 보내지 않아도 연결이 살아 있는 사람은 남는다")
    void t57() throws Exception {
        long before = roomManager.pingIntervalMs;
        roomManager.pingIntervalMs = 400; // 더 줄이면 CI 가 잠깐 느려질 때 살아 있는 사람까지 내보낸다
        restoreAfterTest.add(() -> roomManager.pingIntervalMs = before);
        long id = publishScript("players.onLeave((p) => datastore.set('나감:' + p.name, 1));");
        Client idle = join(id, "가만히"); // 탭을 숨긴 사람처럼 위치를 보내지 않는다. ping 의 답은 라이브러리가 보낸다
        idle.next("init");
        String url = "ws://localhost:" + port + "/ws/play?ticket=" + playTicketService.issue(owner.getId(), "끊긴사람", id, false);
        WebSocket dead = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(url), new WebSocket.Listener() {
            @Override
            public void onOpen(WebSocket webSocket) {
                // request 를 부르지 않으면 아무것도 읽지 않아서 ping 에도 답하지 않는다
            }
        }).get(5, TimeUnit.SECONDS);
        try {
            String deadId = idle.next("join").path("player").path("id").asString();

            assertThat(idle.next("leave").path("id").asString()).isEqualTo(deadId);
            waitUntil(() -> savedKeys(id).contains("나감:끊긴사람"));
            // 먼저 들어온 사람은 ping 을 더 많이 받았다. 답을 세지 않으면 이때 함께 나가 있다
            assertThat(idle.closeStatus).isNotDone();
            assertThat(roomManager.seatsByRoom(id)).containsExactly(1);
        } finally {
            dead.abort();
        }
    }

    @Test
    @DisplayName("스크립트가 사전 명사인지 기다렸다 받는다. 반복문으로 불러도 정해진 수까지만 기다리고, 결과가 온 뒤에는 다시 물을 수 있다")
    void t58() throws Exception {
        long id = publishScript("""
                players.onJoin(async (p) => {
                  const known = await korean.isNoun('사과');
                  const unknown = await korean.isNoun('뷁뷁');
                  const english = await korean.isNoun('apple');
                  const checks = [];
                  for (let i = 0; i < 1000; i++) checks.push(korean.isNoun('사과'));
                  const over = (await Promise.allSettled(checks))
                    .filter((r) => r.status === 'rejected' && r.reason.message.includes('동시에')).length;
                  let again;
                  try { again = await korean.isNoun('사과'); } catch (e) { again = e.message; }
                  p.message([known, unknown, english, over, again].join(' / '));
                });
                """);
        // 가짜 사전에서 처음 찾은 단어는 DB에 저장되므로, 이 테스트가 만든 단어는 끝나면 지운다
        Set<Long> wordIdsBefore = wordRepository.findAll().stream().map(Word::getId).collect(Collectors.toSet());
        try {
            assertThat(join(id, "하준").next("msg").path("text").asString())
                    .isEqualTo("true / false / false / " + (1000 - ScriptRequests.MAX_PENDING_NOUN_CHECKS) + " / true");
        } finally {
            wordRepository.deleteAll(wordRepository.findAll().stream().filter(w -> !wordIdsBefore.contains(w.getId())).toList());
        }
    }

    @Test
    @DisplayName("스크립트가 사전에서 그 글자로 시작하는 명사를 기다렸다 받는다. 고를 단어가 없으면 null")
    void t59() throws Exception {
        long id = publishScript("""
                players.onJoin(async (p) => {
                  const word = await korean.randomNoun({ startsWith: '과' });
                  const none = await korean.randomNoun({ startsWith: '뷁' });
                  p.message(word + ' / ' + none);
                });
                """);
        assertThat(join(id, "하준").next("msg").path("text").asString()).isEqualTo("과자 / null");
    }

    /** 비공개 방이 빈 채로 버티는 시간을 바꾼다. 테스트가 끝나면 원래대로 돌린다 */
    void privateRoomGrace(long millis) {
        long before = roomManager.privateRoomEmptyGraceMs;
        roomManager.privateRoomEmptyGraceMs = millis;
        restoreAfterTest.add(() -> roomManager.privateRoomEmptyGraceMs = before);
    }

    /** 그 게임의 테스트 플레이 방 키. 테스트에서 같이 하기로 들어갈 수 없는지 볼 때 쓴다 */
    String draftRoomKey(long gameAppId) {
        return roomManager.draftRoomKeys(gameAppId).getFirst();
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

    /** 로그인하지 않고 API를 불러 응답의 data를 받는다 */
    JsonNode getData(String path) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
            return mapper.readTree(http.send(request, HttpResponse.BodyHandlers.ofString()).body()).path("data");
        }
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
