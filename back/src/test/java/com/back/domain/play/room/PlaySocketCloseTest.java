package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.TextMessage;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

/** 방이 닫히는 때와 끊긴 사람, 느린 사람 */
class PlaySocketCloseTest extends PlaySocketTestBase {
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
}
