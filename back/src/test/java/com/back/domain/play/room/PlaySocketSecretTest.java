package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.secret.GameSecret;
import com.back.domain.play.secret.GameSecretRepository;
import com.back.domain.play.secret.GameSecretService;
import com.back.domain.play.secret.SecretCipher;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// 실제 서버에 웹소켓으로 접속한다. PlaySocketTestBase처럼 @Transactional로 되돌리지 않고, 만든 게임은 직접 지운다.
// 테스트 전용 암호화 키 (0 32바이트). 실제 환경에서는 쓰지 않는다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "CUSTOM__PLAY__SECRET_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@ActiveProfiles("test")
class PlaySocketSecretTest {
    @Value("${local.server.port}")
    int port;

    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameSecretService gameSecretService;
    @Autowired
    GameSecretRepository gameSecretRepository;
    @Autowired
    MemberService memberService;
    @Autowired
    RoomManager roomManager;
    @Autowired
    PlayTicketService playTicketService;
    @Autowired
    ObjectMapper mapper;
    @Autowired
    EntityManager entityManager;
    @Autowired
    PlatformTransactionManager transactionManager;

    Long gameId;
    WebSocketSession session;

    @AfterEach
    void tearDown() throws Exception {
        if (session != null) session.close();
        long deadline = System.currentTimeMillis() + 5000;
        while (roomManager.roomCount() > 0 && System.currentTimeMillis() < deadline) Thread.sleep(20);
        if (gameId == null) return;
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (String query : new String[]{
                    "delete from GameSecret s where s.gameApp.id = :id",
                    "delete from GameVersion v where v.gameApp.id = :id",
                    "delete from GameApp g where g.id = :id"}) {
                entityManager.createQuery(query).setParameter("id", gameId).executeUpdate();
            }
        });
    }

    @Test
    @DisplayName("풀 수 없는 비밀키가 있는 게임에도 접속되고, 스크립트에는 그 비밀키만 등록되지 않은 것으로 보인다")
    void joinsWithUndecryptableSecret() throws Exception {
        Member owner = memberService.findByUsername("user1").get();
        Place place = Place.template("3d");
        place.script = "players.onJoin((p) => p.message('OLD ' + http.hasSecret('OLD_KEY') + ' / NEW ' + http.hasSecret('NEW_KEY')));";
        GameApp game = gameAppService.create(owner, "비밀키 방", "", place);
        gameId = game.getId();
        gameAppService.publish(owner, gameId);
        SecretCipher oldKey = new SecretCipher("AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
        gameSecretRepository.save(new GameSecret(game, "OLD_KEY", oldKey.encrypt("old", gameId + ":OLD_KEY")));
        gameSecretService.put(owner, gameId, "NEW_KEY", "new");

        String ticket = playTicketService.issue(owner.getId(), "tester", gameId, false);
        BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
        session = new StandardWebSocketClient().execute(new TextWebSocketHandler() {
            @Override
            protected void handleTextMessage(WebSocketSession s, TextMessage message) {
                messages.add(mapper.readTree(message.getPayload()));
            }
        }, "ws://localhost:" + port + "/ws/play?ticket=" + ticket).get(5, TimeUnit.SECONDS);

        assertThat(next(messages, "init").path("title").asString()).isEqualTo("비밀키 방");
        assertThat(next(messages, "msg").path("text").asString()).isEqualTo("OLD false / NEW true");
    }

    private static JsonNode next(BlockingQueue<JsonNode> messages, String type) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode m = messages.poll(100, TimeUnit.MILLISECONDS);
            if (m != null && type.equals(m.path("t").asString())) return m;
        }
        throw new AssertionError("5초 안에 '" + type + "' 메시지가 오지 않았습니다");
    }
}
