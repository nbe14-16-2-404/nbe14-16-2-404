package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.http.HttpGateway;
import com.back.domain.word.word.entity.Word;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

/** 스크립트가 멈추는 때와 밖의 기능(외부 요청, 단어장, 사전) */
class PlaySocketScriptTest extends PlaySocketTestBase {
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
    @DisplayName("순위표 값은 50자까지만 보낸다")
    void t12() throws Exception {
        long id = publishScript("players.onJoin((p) => { p.setStat('긴값', '가'.repeat(100000)); p.setStat('점수', 7); });");
        Client a = join(id, "하준");

        JsonNode stats = a.next("stats").path("rows").get(0).path("stats");
        assertThat(stats.path("긴값").asString()).isEqualTo("가".repeat(50));
        assertThat(stats.path("점수").asInt()).isEqualTo(7);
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
}
