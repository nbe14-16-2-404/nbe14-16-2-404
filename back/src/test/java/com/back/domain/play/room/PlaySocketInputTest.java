package com.back.domain.play.room;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 질문, 블록 클릭, 키 입력, 채팅 */
class PlaySocketInputTest extends PlaySocketTestBase {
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

    @ParameterizedTest(name = "먼저 실행되는 입력: {0}")
    @ValueSource(strings = {"key", "click"})
    @DisplayName("느린 스크립트가 도는 동안 밀린 클릭과 키는 여러 명이 번갈아 보내도 이어서 실행하지 않는다")
    void keyAndClickWhileScriptIsSlow(String first) throws Exception {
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

        Client b = join(id, "서연");
        b.next("init");

        for (int i = 0; i < 3; i++) {
            for (Client client : List.of(a, b)) {
                // 클릭과 키는 쉬는 시간을 따로 더하므로, 먼저 실행된 것이 무엇이든 뒤의 입력이 막히는지 본다
                if (first.equals("click")) client.send(Map.of("t", "click", "id", button));
                for (String key : List.of("E", "F")) client.send(Map.of("t", "key", "key", key));
                if (first.equals("key")) client.send(Map.of("t", "click", "id", button));
            }
        }
        // 자기 입력을 모두 처리한 뒤에 실행된다
        for (Client client : List.of(a, b)) client.send(Map.of("t", "chat", "text", "몇 번?"));
        for (Client client : List.of(a, b)) assertThat(client.nextText()).isEqualTo("실행 1");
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
}
