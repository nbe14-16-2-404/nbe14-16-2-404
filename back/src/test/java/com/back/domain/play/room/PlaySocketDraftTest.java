package com.back.domain.play.room;

import com.back.domain.play.datastore.DataStoreScope;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

/** 테스트 플레이 방과 게임 삭제 */
class PlaySocketDraftTest extends PlaySocketTestBase {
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

    /** 이 테스트의 게임에서 저장소 범위(scope)별로 open·close가 불린 횟수 */
    long scopeCalls(String method, DataStoreScope scope) {
        return mockingDetails(dataStoreService).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals(method))
                .filter(i -> Long.valueOf(gameId).equals(i.getArguments()[0]))
                .filter(i -> scope.equals(i.getArguments()[1]))
                .count();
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
}
