package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.playcount.PlayCount;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 입장과 방 배정, 같이 하기 */
class PlaySocketJoinTest extends PlaySocketTestBase {
    @Test
    @DisplayName("발행된 게임에 접속하면 방에 들어가 init 메시지로 게임 정보와 맵을 받고, 템플릿 스크립트가 인사한다")
    void t1() throws Exception {
        Client client = join(gameId, "하준");

        JsonNode init = client.next("init");
        assertThat(init.path("title").asString()).isEqualTo("방 테스트");
        assertThat(init.path("draft").asBoolean()).isFalse();
        assertThat(init.path("parts").size()).isEqualTo(2); // 템플릿 맵: 바닥판 + 스폰 지점
        assertThat(init.path("players").size()).isEqualTo(1);
        assertThat(init.path("players").get(0).path("name").asString()).isEqualTo("하준");
        assertThat(roomManager.playerCount(gameId)).isEqualTo(1);
        assertThat(client.next("msg").path("text").asString()).isEqualTo("어서 오세요, 하준님!");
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

    /** 그 게임의 테스트 플레이 방 키. 테스트에서 같이 하기로 들어갈 수 없는지 볼 때 쓴다 */
    String draftRoomKey(long gameAppId) {
        return roomManager.draftRoomKeys(gameAppId).getFirst();
    }

    /** 로그인하지 않고 API를 불러 응답의 data를 받는다 */
    JsonNode getData(String path) throws Exception {
        try (HttpClient http = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build();
            return mapper.readTree(http.send(request, HttpResponse.BodyHandlers.ofString()).body()).path("data");
        }
    }
}
