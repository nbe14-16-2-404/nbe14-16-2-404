package com.back.domain.play.script;

import static java.time.Duration.ofSeconds;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.back.domain.play.game.sample.GameSample;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.ScriptModule;
import com.back.standard.util.DueumRule;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 회원 스크립트 샌드박스 검증. 방(Room) 없이 가짜 Target 으로 스크립트만 돌려 본다.
 */
class ServerScriptTest {

    static final String PARTS = """
            [{"id":"a","name":"Lava","kind":"Part","position":[0,0,0],"size":[4,1,4],"color":"#ff0000","transparency":0,"canCollide":true}]
            """;

    /** 스크립트가 플랫폼에 한 부탁을 기록만 하는 가짜 */
    static class Recorder implements HostApi.Target {
        final List<String> calls = new ArrayList<>();
        final Map<String, String> store = new HashMap<>();

        public void setPart(String id, String key, String v) { calls.add("setPart " + id + " " + key + " " + v); }
        public String createPart(String json) { calls.add("create " + json); return json.replace("{", "{\"id\":\"s1\","); }
        public void destroyPart(String id) { calls.add("destroy " + id); }
        public void movePart(String id, String to, double seconds) { calls.add("move " + id + " " + to + " " + seconds); }
        public String partPosition(String id) { return "[1,2,3]"; }
        public void setClickable(String id) { calls.add("clickable " + id); }
        public void listenKey(String key) { calls.add("listenKey " + key); }
        public void setKeyLabel(String key, String label) { calls.add("keyLabel " + key + " " + label); }
        public void setPlayerKeyLabel(String id, String key, String label) { calls.add("playerKeyLabel " + id + " " + key + " " + label); }
        public String playerPosition(String id) { return "[1,2,3]"; }
        public void respawn(String id) { calls.add("respawn " + id); }
        public void setRespawnPosition(String id, String position) { calls.add("respawnPosition " + id + " " + position); }
        public void setMovement(String id, double walk, double jump, boolean variable) { calls.add("movement " + id + " " + walk + " " + jump + (variable ? " variable" : "")); }
        public void launchPlayer(String id, double power) { calls.add("launch " + id + " " + power); }
        public String setScreenText(String id, String text) { calls.add("screenText " + id + " " + text); return text; }
        public int ask(String id, int askId, String question, String choices) { calls.add("ask " + id + " " + askId + " " + question + " " + choices); return -1; }
        public int closeQuestion(String id) { calls.add("closeQuestion " + id); return -1; }
        public void message(String id, String text) { calls.add("message " + id + " " + text); }
        public void broadcast(String text) { calls.add("broadcast " + text); }
        public void setPlayerColor(String id, String color) { calls.add("color " + id + " " + color); }
        public void setPlayerScale(String id, double scale) { calls.add("scale " + id + " " + scale); }
        public void setPlayerTransparency(String id, double transparency) { calls.add("transparency " + id + " " + transparency); }
        public void setStat(String id, String key, String v) { calls.add("stat " + id + " " + key + " " + v); }
        public void setTimer(int id, double ms, boolean repeat) { calls.add("timer " + id + " " + (long) ms + " " + repeat); }
        public void clearTimer(int id) { calls.add("clearTimer " + id); }
        public String storeGet(String key) { return store.get(key); }
        public String storeSet(String key, String v) { store.put(key, v); return null; }
        public void storeRemove(String key) { store.remove(key); }
        public void log(String level, String text) { calls.add("log " + level + " " + text); }
        public void teleportPlayer(String id, String pos) { calls.add("teleport " + id + " " + pos); }
        public boolean hasSecret(String name) { return false; }
        public String fetch(int id, String url, String opts) { calls.add("fetch " + id + " " + url + " " + opts); return null; }

        public String saveToVocabulary(int id, String playerId, String word) { calls.add("vocabulary " + id + " " + playerId + " " + word); return null; }
        public String checkNoun(int id, String word) {
            if (word.equals("거절")) return "동시에 확인할 수 있는 단어 수(20)를 넘었습니다";
            calls.add("noun " + id + " " + word);
            return null;
        }
        public String randomNoun(int id, String firstChar, int maxLength) {
            if (firstChar.equals("라")) return "동시에 확인할 수 있는 단어 수(20)를 넘었습니다";
            calls.add("randomNoun " + id + " " + firstChar + " " + maxLength);
            return null;
        }

        public boolean hasProduct(String code) { return code.equals("CHECKPOINT"); }
        public String promptPurchase(String playerId, String code) {
            if (playerId.startsWith("guest")) return "로그인이 필요합니다";
            calls.add("prompt " + playerId + " " + code);
            return null;
        }

        List<Integer> timerIds() {
            return calls.stream().filter(c -> c.startsWith("timer ")).map(c -> Integer.parseInt(c.split(" ")[1])).toList();
        }
    }

    @Test
    void 이벤트_핸들러와_API가_플랫폼_호출로_바뀐다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const lava = workspace.find('Lava');
                lava.onTouched((player) => {
                  player.respawn();
                  lava.color = '#00ff00';
                  datastore.set('hits', (datastore.get('hits') || 0) + 1);
                });
                players.onJoin((p) => p.setStat('코인', 0));
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("touch", "{\"playerId\":\"u1\",\"partId\":\"a\"}");
            s.dispatch("touch", "{\"playerId\":\"u1\",\"partId\":\"a\"}");
        }
        assertThat(r.calls).containsExactly(
                "stat u1 코인 0",
                "respawn u1",
                "setPart a color \"#00ff00\"",
                "respawn u1",
                "setPart a color \"#00ff00\"");
        assertThat(r.store).containsEntry("hits", "2");
    }

    @Test
    void ask는_누른_선택지를_돌려주고_바뀌거나_나가거나_시간이_지나면_null이다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin(async (player) => {
                  const show = (name) => (answer) => print(name, answer === null ? 'null' : typeof answer + ' ' + answer);
                  player.ask('첫째', ['가']).then(show('첫째'));
                  await player.ask('몇 개?', [1, 2]).then(show('둘째'));
                  await player.ask('빨리', ['O', 'X'], 5).then(show('셋째'));
                  await player.ask('넷째', ['O']).then(show('넷째'));
                  player.ask('또', ['O']); // 나간 뒤에는 오류로 알린다
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("answer", "{\"playerId\":\"u1\",\"id\":1,\"choice\":0}"); // 이미 바뀐 질문의 답
            s.dispatch("answer", "{\"playerId\":\"u1\",\"id\":2,\"choice\":1}");
            for (int id : List.of(1, 2)) s.dispatch("timer", "{\"id\":" + id + "}");
            s.dispatch("leave", "{\"id\":\"u1\"}");
        }
        assertThat(r.calls).containsExactly(
                "ask u1 1 첫째 [\"가\"]",
                "timer 1 1000 false",
                "ask u1 2 몇 개? [\"1\",\"2\"]",
                "log info 둘째 number 2",
                "timer 2 5000 false",
                "ask u1 3 빨리 [\"O\",\"X\"]",
                "log info 첫째 null",
                "closeQuestion u1",
                "log info 셋째 null",
                "ask u1 4 넷째 [\"O\"]",
                "log info 넷째 null",
                r.calls.getLast());
        assertThat(r.calls.getLast()).startsWith("log error").contains("이미 나간 플레이어");
    }

    @Test
    void ask로_되묻는_스크립트_둘이_서로_끊어도_멈추지_않고_답을_받는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onKey('E', async (player) => {
                  while ((await player.ask('1+1?', [1, 2])) !== 2);
                  player.message('정답');
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            for (int i = 0; i < 2; i++) s.dispatch("key", "{\"playerId\":\"u1\",\"key\":\"E\"}");
            s.dispatch("timer", "{\"id\":1}");
            assertThat(r.calls).filteredOn(c -> c.startsWith("ask ")).hasSize(3);
            s.dispatch("answer", "{\"playerId\":\"u1\",\"id\":3,\"choice\":1}");
        }
        assertThat(r.calls).contains("message u1 정답").noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 타이머가_꽉_차서_ask가_실패해도_떠_있던_질문은_그대로다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((player) => {
                  player.ask('첫째', ['O']).then((pick) => print('첫째 ' + pick));
                  for (let i = 0; i < 499; i++) after(600, () => {});
                  try { player.ask('둘째', ['X'], 5); } catch (e) { print(e.message); }
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            for (int id : r.timerIds()) s.dispatch("timer", "{\"id\":" + id + "}");
            s.dispatch("answer", "{\"playerId\":\"u1\",\"id\":1,\"choice\":0}");
        }
        assertThat(r.calls).contains("log info 타이머는 동시에 500개까지입니다", "log info 첫째 O")
                .doesNotContain("closeQuestion u1").noneMatch(c -> c.startsWith("ask u1 2"));
    }

    @Test
    void ask에_잘못된_값을_넘기면_질문을_띄우지_않고_오류가_난다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((player) => {
                  const wrong = [[' ', ['O']], [undefined, ['O']], ['?', []], ['?', 'O'], ['?', ['']], ['?', ['O', null]],
                    ['?', [1, 2, 3, 4, 5, 6, 7]], ['?', ['O'], 0], ['?', ['O'], 601], ['?', ['O'], '5']];
                  for (const args of wrong) try { player.ask(...args); print('통과'); } catch (e) { print(e.name); }
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
        }
        assertThat(r.calls).hasSize(10).containsOnly("log info TypeError");
    }

    @Test
    void 튕기기와_점프_높이_조절은_맞는_값만_받고_나간_플레이어는_무시한다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((player) => {
                  player.launch(60);
                  for (const power of [0, 60.1, NaN, '30']) try { player.launch(power); } catch (e) { print(e.message); }
                  print(player.variableJump);
                  player.variableJump = true;
                  try { player.variableJump = 1; } catch (e) { print(e.message); }
                  player.jumpPower = 30;
                  print(player.variableJump);
                  after(1, () => { player.launch(30); player.variableJump = true; print('나간 뒤 ' + player.variableJump); });
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            String error = "log info launch 의 힘은 0보다 크고 60 이하인 숫자여야 합니다";
            assertThat(r.calls).containsExactly(
                    "launch u1 60.0", error, error, error, error,
                    "log info false",
                    "movement u1 16.0 22.0 variable",
                    "log info variableJump 는 true 나 false 여야 합니다",
                    "movement u1 16.0 30.0 variable",
                    "log info true",
                    "timer 1 1000 false");

            r.calls.clear();
            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("timer", "{\"id\":1}");
            assertThat(r.calls).containsExactly("log info 나간 뒤 false");
        }
    }

    @Test
    void 속도와_점프를_바꿀_수_있고_범위를_벗어나면_오류가_난다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                let first;
                const attempt = (fn) => { try { fn(); } catch (e) { print(e.message); } };
                players.onJoin((player) => {
                  first ??= player;
                  print(player.walkSpeed, player.jumpPower);
                  player.walkSpeed = 0;
                  player.jumpPower = 60;
                  attempt(() => { player.walkSpeed = 50.1; });
                  attempt(() => { player.walkSpeed = NaN; });
                  attempt(() => { player.jumpPower = '30'; });
                  print(player.walkSpeed, player.jumpPower);
                });
                players.onChat(() => { first.walkSpeed = 30; print('나간 뒤 ' + first.walkSpeed); });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            assertThat(r.calls).containsExactly(
                    "log info 16 22",
                    "movement u1 0.0 22.0",
                    "movement u1 0.0 60.0",
                    "log info walkSpeed 는 0~50 숫자여야 합니다",
                    "log info walkSpeed 는 0~50 숫자여야 합니다",
                    "log info jumpPower 는 0~60 숫자여야 합니다",
                    "log info 0 60");

            // 나간 플레이어를 들고 있다가 바꿔도 오류가 나지 않는다
            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            r.calls.clear();
            s.dispatch("chat", "{\"playerId\":\"u2\",\"text\":\"안녕\"}");
            assertThat(r.calls).containsExactly("log info 나간 뒤 16");
        }
    }

    @Test
    void 천천히_옮기기는_값을_검사하고_잘못된_값은_하던_이동을_끊지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const lava = workspace.find('Lava');
                lava.moveTo([0, 10, 0], 600).then((arrived) => print('도착 ' + arrived));
                for (const [to, sec] of [[[0, 1], 3], [[0, NaN, 0], 3], [[0, 1, 0], 0], [[0, 1, 0], 600.1], [[0, 1, 0], NaN], [[0, 1, 0], '3'], [[0, 1, 0]]])
                  try { lava.moveTo(to, sec); } catch (e) { print(e.message); }
                """, List.of(), PARTS, r)) {
            String badPosition = "log info position 은 [x, y, z] 숫자 배열이어야 합니다";
            String badSeconds = "log info moveTo 의 시간(초)은 0보다 크고 600 이하인 숫자여야 합니다";
            assertThat(r.calls).containsExactly("move a [0,10,0] 600.0",
                    badPosition, badPosition, badSeconds, badSeconds, badSeconds, badSeconds, badSeconds);
            r.calls.clear();
            s.dispatch("moved", "{\"ids\":[\"a\"]}");
        }
        assertThat(r.calls).containsExactly("log info 도착 true");
    }

    @Test
    void 함께_도착한_블록은_먼저_이어진_코드가_다시_옮겨도_도착한_것으로_알린다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const a = workspace.find('Lava'), b = workspace.create({ name: 'B' });
                a.moveTo([0, 1, 0], 1).then(() => b.moveTo([0, 2, 0], 1));
                b.moveTo([0, 1, 0], 1).then((arrived) => print('도착 ' + arrived));
                """, List.of(), PARTS, r)) {
            s.dispatch("moved", "{\"ids\":[\"a\",\"s1\"]}");
        }
        assertThat(r.calls).endsWith("move s1 [0,2,0] 1.0", "log info 도착 true");
    }

    @Test
    void 화면_글자는_문자열과_숫자를_받고_나간_플레이어에게는_보내지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                let first;
                players.onJoin((player) => {
                  first ??= player;
                  for (const value of ['1라운드', 30, null, undefined]) {
                    player.screenText = value;
                    print(toText(player.screenText));
                  }
                  try { player.screenText = { a: 1 }; } catch (e) { print(e.message); }
                });
                players.onChat(() => { first.screenText = '끝'; print('나간 뒤 ' + toText(first.screenText)); });
                const toText = (value) => typeof value + '[' + value + ']';
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            assertThat(r.calls).containsExactly(
                    "screenText u1 1라운드", "log info string[1라운드]",
                    "screenText u1 30", "log info string[30]",
                    "screenText u1 ", "log info string[]",
                    "screenText u1 ", "log info string[]",
                    "log info screenText 는 문자열이나 숫자여야 합니다");

            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            r.calls.clear();
            s.dispatch("chat", "{\"playerId\":\"u2\",\"text\":\"안녕\"}");
            assertThat(r.calls).containsExactly("log info 나간 뒤 string[]");
        }
    }

    @Test
    void 블록을_클릭하면_onClicked가_실행되고_지운_블록은_실행하지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const lava = workspace.find('Lava');
                lava.onClicked((player, part) => player.message(part.name));
                lava.onClicked((player, part) => part.destroy());
                lava.onClicked((player) => player.message('지운 뒤'));
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("touch", "{\"playerId\":\"u1\",\"partId\":\"a\"}"); // 닿은 것은 클릭이 아니다
            s.dispatch("click", "{\"playerId\":\"u1\",\"partId\":\"a\"}");
            s.dispatch("click", "{\"playerId\":\"u1\",\"partId\":\"a\"}");
        }
        assertThat(r.calls).containsExactly("clickable a", "message u1 Lava", "destroy a");
    }

    @Test
    void 플레이어의_회원_번호와_닉네임은_읽기만_할_수_있고_나간_뒤에도_읽는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const show = (player) => print(typeof player.memberId + ' ' + player.memberId + ' ' + player.nickname + ' ' + player.name);
                players.onJoin((player) => {
                  for (const key of ['memberId', 'nickname']) {
                    try { player[key] = 1; } catch (e) { }
                    try { Object.defineProperty(player, key, { value: 1 }); } catch (e) { print(e.name); }
                  }
                  show(player);
                  after(1, () => show(player));
                });
                players.onLeave(show);
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"memberId\":7,\"name\":\"철수\"}");
            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("timer", "{\"id\":1}");
        }
        String shown = "log info number 7 철수 철수";
        assertThat(r.calls).containsExactly("log info TypeError", "log info TypeError", shown, "timer 1 1000 false", shown, shown);
    }

    @Test
    void 플레이어_색을_읽고_바꾸고_나간_뒤에는_바꾸지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((player) => {
                  print(player.color);
                  player.color = '#FF0000';
                  for (const color of ['red', '#f00', null]) try { player.color = color; } catch (e) { print(e.name); }
                  print(player.color);
                  after(1, () => { player.color = '#00ff00'; print(player.color === null); });
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\",\"color\":\"#123456\"}");
            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("timer", "{\"id\":1}");
        }
        assertThat(r.calls).containsExactly(
                "log info #123456", "color u1 #FF0000",
                "log info TypeError", "log info TypeError", "log info TypeError",
                "log info #FF0000", "timer 1 1000 false", "log info true");
    }

    @Test
    void 플레이어_크기를_읽고_바꾸고_나간_뒤에는_바꾸지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((player) => {
                  print(player.scale);
                  player.scale = 1.5;
                  for (const value of ['2', NaN, 0.49, 3.01, null]) try { player.scale = value; } catch (e) { print(e.message); }
                  print(player.scale);
                  after(1, () => { player.scale = 2; print(player.scale === null); });
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("timer", "{\"id\":1}");
        }
        String error = "log info scale 은 0.5~3 숫자여야 합니다";
        assertThat(r.calls).containsExactly(
                "log info 1", "scale u1 1.5",
                error, error, error, error, error,
                "log info 1.5", "timer 1 1000 false", "log info true");
    }

    @Test
    void 플레이어_투명도를_읽고_바꾸고_나간_뒤에는_바꾸지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((player) => {
                  print(player.transparency);
                  player.transparency = 0.25;
                  for (const value of ['1', NaN, -0.1, 1.1, null]) try { player.transparency = value; } catch (e) { print(e.message); }
                  print(player.transparency);
                  after(1, () => { player.transparency = 1; print(player.transparency === null); });
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\",\"color\":\"#123456\"}");
            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("timer", "{\"id\":1}");
        }
        String error = "log info transparency 는 0~1 숫자여야 합니다";
        assertThat(r.calls).containsExactly(
                "log info 0", "transparency u1 0.25",
                error, error, error, error, error,
                "log info 0.25", "timer 1 1000 false", "log info true");
    }

    @Test
    void onKey는_영문자나_숫자_한_글자만_받고_이동_키는_이유를_알려_준다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onKey('e', (player) => player.message('첫째'));
                players.onKey('E', (player) => player.message('둘째'));
                players.onKey('1', (player) => player.message('숫자'));
                for (const key of ['w', 'A', 'S', 'd', ' ', 'Space', 'Enter', 'ArrowUp', 'EE', '', 'ㄷ', 1, null, ['E']]) {
                  try { players.onKey(key, () => {}); print('통과'); } catch (e) { print(e.name + (e.message.includes('이동') ? ' 이동' : '')); }
                }
                try { players.onKey('F'); } catch (e) { print(e.name); }
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("key", "{\"playerId\":\"u1\",\"key\":\"E\"}");
        }
        List<String> expected = new ArrayList<>(List.of("listenKey E", "listenKey 1"));
        expected.addAll(Collections.nCopies(4, "log info TypeError 이동"));
        expected.addAll(Collections.nCopies(11, "log info TypeError"));
        expected.addAll(List.of("message u1 첫째", "message u1 둘째"));
        assertThat(r.calls).containsExactlyElementsOf(expected);
    }

    @Test
    void 되살아날_자리는_좌표나_null만_받고_나간_플레이어에게는_보내지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                let first;
                players.onJoin((player) => {
                  first ??= player;
                  print(String(player.respawnPosition));
                  const at = [1, 2, 3];
                  player.respawnPosition = at;
                  at[1] = 99;
                  player.respawnPosition[1] = 99;
                  print(player.respawnPosition);
                  for (const value of [[1, 2], '1,2,3', undefined, [1, -80, 3]]) {
                    try { player.respawnPosition = value; print('받음'); } catch (e) { print(e.message.slice(0, 17)); }
                  }
                  player.respawnPosition = null;
                  print(String(player.respawnPosition));
                });
                players.onRespawn((player) => print('되살아남 ' + player.name));
                players.onChat(() => { first.respawnPosition = [0, 0, 0]; });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            assertThat(r.calls).containsExactly(
                    "log info null",
                    "respawnPosition u1 [1,2,3]", "log info [1,2,3]",
                    "log info respawnPosition 은",
                    "log info respawnPosition 은",
                    "log info respawnPosition 은",
                    "log info respawnPosition 의",
                    "respawnPosition u1 null", "log info null");

            r.calls.clear();
            s.dispatch("respawn", "{\"playerId\":\"u1\"}");
            assertThat(r.calls).containsExactly("log info 되살아남 철수");

            s.dispatch("leave", "{\"id\":\"u1\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            r.calls.clear();
            s.dispatch("chat", "{\"playerId\":\"u2\",\"text\":\"안녕\"}");
            s.dispatch("respawn", "{\"playerId\":\"u1\"}");
            assertThat(r.calls).isEmpty();
        }
    }

    @Test
    void 블록에서_벗어나면_onTouchEnded만_실행되고_지운_블록은_실행하지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const lava = workspace.find('Lava');
                lava.onTouched((player) => player.message('닿음'));
                lava.onTouchEnded((player, part) => player.message('끝 ' + part.name));
                players.onChat(() => lava.destroy());
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            touch(s, "u1", "a");
            s.dispatch("touchEnded", "{\"playerId\":\"u1\",\"partId\":\"a\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"지우기\"}");
            s.dispatch("touchEnded", "{\"playerId\":\"u1\",\"partId\":\"a\"}");
        }
        assertThat(r.calls).containsExactly("message u1 닿음", "message u1 끝 Lava", "destroy a");
    }

    @Test
    void touchingPlayers는_핸들러가_없는_블록에서도_들어온_순서로_주고_지운_블록이면_비어_있다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const lava = workspace.find('Lava');
                const show = () => print(lava.touchingPlayers().map((p) => p.name).join() || '없음');
                players.onChat((player, text) => {
                  if (text === '고치기') lava.touchingPlayers().length = 0;
                  if (text === '지우기') lava.destroy();
                  show();
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            chat(s, "보기");
            touch(s, "u2", "a");
            touch(s, "u1", "a");
            chat(s, "고치기");
            s.dispatch("touchEnded", "{\"playerId\":\"u2\",\"partId\":\"a\"}");
            chat(s, "보기");
            chat(s, "지우기");
            touch(s, "u2", "a"); // 같은 틱에 앞 블록의 핸들러가 지운 블록도 닿음이 올 수 있다
            chat(s, "보기");
        }
        assertThat(r.calls).containsExactly(
                "log info 없음", "log info 철수,영희", "log info 철수", "destroy a", "log info 없음", "log info 없음");
    }

    private static void chat(ServerScript s, String text) {
        s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"" + text + "\"}");
    }

    @Test
    void 저장값을_지우면_undefined가_나오고_없는_키를_지워도_괜찮다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                datastore.set('a', 1);
                datastore.set('b', 2);
                datastore.remove('a');
                datastore.remove('없음');
                print(String(datastore.get('a')), datastore.get('b'));
                """, List.of(), PARTS, r)) {
        }
        assertThat(r.calls).containsExactly("log info undefined 2");
        assertThat(r.store).containsOnlyKeys("b");
    }

    @Test
    void Java와_호스트_객체에_접근할_수_없다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                print(typeof Java, typeof Polyglot, typeof host, typeof load);
                """, List.of(), PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        assertThat(r.calls).containsExactly("log info undefined undefined undefined undefined");
    }

    @Test
    void 무한_루프는_스크립트만_멈춘다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("players.onJoin(() => { while (true) {} });", List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            assertThat(s.isDead()).isTrue();
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"b\"}"); // 멈춘 뒤에는 무시
        }
        assertThat(r.calls).hasSize(1);
        assertThat(r.calls.getFirst()).startsWith("log error 스크립트가 너무 오래");
    }

    @Test
    void 메모리를_한_번에_많이_쓰면_스크립트만_멈춘다() {
        for (String code : List.of(
                "let s = 'ab'; while (true) { s = s + s; s.charCodeAt(1); }",
                "const k = []; while (true) k.push(new Array(1e5).fill(7));",
                "[...new Array(3e7)];")) {
            Recorder r = new Recorder();
            try (ServerScript s = new ServerScript("players.onJoin(() => { " + code + " });", List.of(), PARTS, r)) {
                s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
                assertThat(s.isDead()).as(code).isTrue();
                s.dispatch("join", "{\"id\":\"u2\",\"name\":\"b\"}"); // 멈춘 뒤에는 무시
            }
            assertThat(r.calls).as(code).hasSize(1);
            assertThat(r.calls.getFirst()).startsWith("log error 스크립트가 메모리를 너무 많이");
        }
    }

    @Test
    void 내장_함수_하나가_오래_돌아도_시간_제한으로_멈춘다() {
        for (String code : List.of(
                "/^(a+)+\\1b$/.test('a'.repeat(40));",
                "const s = 'x'.repeat(1 << 22); for (let i = 0; i < 300000; i++) s.lastIndexOf('y' + i);")) {
            Recorder r = new Recorder();
            try (ServerScript s = new ServerScript("players.onJoin(() => { " + code + " });", List.of(), PARTS, r)) {
                assertTimeoutPreemptively(ofSeconds(20), () -> s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}"), code);
                assertThat(s.isDead()).as(code).isTrue();
            }
            assertThat(r.calls).as(code).hasSize(1);
            assertThat(r.calls.getFirst()).startsWith("log error 스크립트가 너무 오래");
        }
    }

    /** 배열 내장 함수는 도는 동안 밖에서 멈출 수 없어서, 시작하기 전에 길이로 막는다 */
    @Test
    void 길이를_속인_배열로_방을_세울_수_없다() {
        for (String code : List.of(
                "Array.prototype.indexOf.call({ length: 9e15 }, 1);",
                "Array.prototype.forEach.call(Object.create({ length: 9e15 }), () => {});",
                "let n = 0; Array.prototype.indexOf.call({ get length() { return n++ ? 9e15 : 1; } }, 1);",
                "const f = () => {}; Object.defineProperty(f, 'length', { value: 9e15 }); Array.prototype.indexOf.call(f, 1);",
                "class X extends Uint8Array { get length() { return 9e15; } } Array.prototype.indexOf.call(new X(1), 1);",
                "const a = []; a.length = 4294967295; a.indexOf(1);",
                "Array.from({ length: 9e15 });",
                "Object.prototype[7] = 1; const a = []; a.length = 4294967295; [a].flat();", // 안쪽 배열
                "Object.prototype[7] = 1; const a = []; a.length = 4294967295; [1].flatMap(() => a);")) {
            Recorder r = new Recorder();
            ServerScript s = new ServerScript("players.onJoin(() => { " + code + " });", List.of(), PARTS, r);
            assertTimeoutPreemptively(ofSeconds(20), () -> s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}"), code);
            assertThat(s.isDead()).as(code).isFalse(); // 잡을 수 있는 오류라서 스크립트는 계속 돈다
            assertThat(r.calls).as(code).singleElement().asString().contains("RangeError: 배열은 1000000칸까지만");
            s.close();
        }
    }

    /** concat 은 큰 길이를 줘도 오래 돌지 않아서 막지 않았다. GraalJS 를 올린 뒤 달라지면 여기서 알 수 있다 */
    @Test
    void 길이를_속인_값을_concat_에_넣어도_오래_돌지_않는다() {
        String spread = "[Symbol.isConcatSpreadable]: true";
        for (String code : List.of(
                "[].concat({ length: 9e15, " + spread + " });",
                "[].concat({ length: 4294967294, " + spread + " });",
                "Object.prototype[7] = 1; [].concat({ length: 4294967294, get 9() { return 1; }, " + spread + " });",
                "const a = []; a.length = 4294967295; Object.defineProperty(a, 5, { get() { return 1; } }); [].concat(a);")) {
            try (ServerScript s = new ServerScript("players.onJoin(() => { " + code + " });", List.of(), PARTS, new Recorder())) {
                assertTimeoutPreemptively(ofSeconds(5), () -> s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}"), code);
                assertThat(s.isDead()).as(code).isFalse();
            }
        }
    }

    @Test
    void 큰_배열에_flat_을_써도_스크립트가_멈추지_않는다() {
        for (String code : List.of(
                "new Array(3e5).fill(1).flat().length",
                "new Array(3e4).fill([1, 2]).flat().length * 5",
                "new Array(300).fill(new Array(1000).fill(1)).flat().length",
                "[new Array(3e5).fill(1)].flat().length", // 원소를 push 의 인자로 넘기므로 인자 수 한도에도 걸리지 않아야 한다
                "new Array(2e4).fill(1).flatMap((x) => [x, x]).length * 7.5")) {
            Recorder r = new Recorder();
            try (ServerScript s = new ServerScript("players.onJoin(() => print(" + code + "));", List.of(), PARTS, r)) {
                s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
                assertThat(r.calls).as(code).containsExactly("log info 300000");
            }
        }
    }

    @Test
    void 길이를_막아도_보통_배열_코드는_그대로_동작한다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                print([3, 1, 2].sort().map((x) => x * 2), [1, [2]].flat(), [1, 2].concat([3]).join('-'), String([1, 2]));
                print(Array.from('가나'), Array.from({ length: 3 }, (_, i) => i), Array.from(new Uint8Array(2)), Array.from(new Map([[1, 2]])));
                print([1, , [2, [3, [4]]]].flat(), [1, [2, [3, [4]]]].flat(Infinity), [[1]].flat(0), [1, 2].flatMap((x, i) => [x, [i]]));
                print([1, undefined, , [undefined, , 2]].flat().length, [[1]].flat(NaN), Array.prototype.flat.call({ length: 2, 0: 1, 1: [2] }));
                print(typeof Proxy);
                (function () { print(Array.prototype.slice.call(arguments), Array.prototype.slice.call('abc')); })(1, 2);
                """, List.of(), PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        assertThat(r.calls).containsExactly(
                "log info [2,4,6] [1,2] 1-2-3 1,2",
                "log info [\"가\",\"나\"] [0,1,2] [0,0] [[1,2]]",
                "log info [1,2,[3,[4]]] [1,2,3,4] [[1]] [1,[0],2,[1]]",
                "log info 4 [[1]] [1,2]",
                "log info undefined",
                "log info [1,2] [\"a\",\"b\",\"c\"]");
    }

    @Test
    void 이벤트마다_조금씩_쓰는_것은_합이_커도_멈추지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("players.onChat(() => { new Array(1e6).fill(1.5); });", List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            for (int i = 0; i < 30; i++) s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}"); // 한 번에 약 24MB, 모두 700MB
            assertThat(r.calls).isEmpty(); // 멈췄으면 이유가 여기에 남는다
            assertThat(s.isDead()).isFalse();
        }
    }

    @Test
    void 한_스크립트가_기본_객체를_바꿔도_다른_스크립트는_메모리를_더_쓰지_않는다() {
        new ServerScript("Object.prototype[7] = 1; Array.prototype[7] = 1;", List.of(), PARTS, new Recorder()).close();
        Recorder r = new Recorder();
        // 영향을 받으면 이벤트당 약 180MB를 써서 멈춘다
        try (ServerScript s = new ServerScript("players.onChat(() => { new Array(1e6).fill(1.5); });", List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            for (int i = 0; i < 10; i++) s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}");
            assertThat(r.calls).isEmpty();
        }
    }

    @Test
    void 멈춘_스크립트가_쌓아_둔_메모리는_다음_이벤트를_기다리지_않고_돌려받는다() throws Exception {
        try (ServerScript s = new ServerScript(
                "const k = []; players.onChat(() => { k.push(new Array(2e5).fill(1.5)); });", List.of(), PARTS, new Recorder())) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            for (int i = 0; i < 60; i++) s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}"); // 약 90MB
            long before = usedHeapAfterGc();
            s.memory.exceed(ScriptMemoryGuard.Reason.MEMORY).join();
            // GC 는 바로 끝난다는 보장이 없어서, 줄어들 때까지 잠깐 다시 잰다
            long freed = 0;
            for (int i = 0; i < 50 && freed < 50L << 20; i++) {
                if (i > 0) Thread.sleep(100);
                freed = before - usedHeapAfterGc();
            }
            assertThat(freed).isGreaterThan(50L << 20);
        }
    }

    static long usedHeapAfterGc() {
        System.gc();
        return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
    }

    @Test
    void 이벤트_사이에_닫혀도_다음_이벤트에서_멈춘_이유를_한_번만_알린다() throws Exception {
        for (var expected : Map.of(
                ScriptMemoryGuard.Reason.MEMORY, "log error 스크립트가 메모리를 너무 많이",
                ScriptMemoryGuard.Reason.TIME, "log error 스크립트가 너무 오래").entrySet()) {
            Recorder r = new Recorder();
            try (ServerScript s = new ServerScript("players.onJoin(() => print('입장'));", List.of(), PARTS, r)) {
                s.memory.exceed(expected.getKey()).join(); // 감시 스레드가 이벤트 사이에 멈춘 것과 같다
                assertThat(r.calls).isEmpty();
                s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
                s.dispatch("join", "{\"id\":\"u2\",\"name\":\"b\"}");
                assertThat(s.isDead()).isTrue();
            }
            assertThat(r.calls).hasSize(1);
            assertThat(r.calls.getFirst()).startsWith(expected.getValue());
        }
    }

    @Test
    void 한_이벤트에서_쓰고_바로_버리는_정도로는_멈추지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript(
                "players.onChat(() => { for (let i = 0; i < 100; i++) new Array(1e5).fill(1); });", List.of(), PARTS, r)) { // 약 40MB
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            for (int i = 0; i < 5; i++) s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}");
            assertThat(r.calls).isEmpty();
            assertThat(s.isDead()).isFalse();
        }
    }

    @Test
    void 핸들러_하나의_오류는_다른_핸들러를_막지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin(() => { nope(); });
                players.onJoin((p) => p.message('hi'));
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
        }
        assertThat(r.calls).containsExactly(
                "log error ReferenceError: nope is not defined (server.js:1)",
                "message u1 hi");
    }

    @Test
    void 채팅과_비동기_fetch() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onChat(async (player, text) => {
                  const res = await http.fetch('https://example.com/api', { query: { q: text } });
                  player.message(res.status + ' ' + res.json().answer);
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"사과\"}");
            assertThat(r.calls).containsExactly("fetch 1 https://example.com/api {\"query\":{\"q\":\"사과\"}}");
            // 응답은 나중에 따로 온다. 그때 await 뒤 코드가 이어서 실행된다
            s.dispatch("fetch", "{\"id\":1,\"response\":\"{\\\"status\\\":200,\\\"headers\\\":{},\\\"text\\\":\\\"{\\\\\\\"answer\\\\\\\":42}\\\"}\"}");
        }
        assertThat(r.calls).last().isEqualTo("message u1 200 42");
    }

    @Test
    void fetch_실패는_await_에서_예외가_된다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin(async (p) => {
                  try { await http.fetch('https://x.com'); } catch (e) { p.message('실패: ' + e.message); }
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            s.dispatch("fetch", "{\"id\":1,\"error\":\"허용되지 않은 도메인\"}");
        }
        assertThat(r.calls).last().isEqualTo("message u1 실패: 허용되지 않은 도메인");
    }

    @Test
    void korean_단어_고르기는_결과를_기다렸다가_받고_잘못된_값은_예외가_난다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((p) => {
                  const show = (label, options) => korean.randomNoun(options).then(
                    (word) => p.message(label + ' ' + word),
                    (e) => p.message(label + ' ' + e.name + ': ' + e.message));
                  show('a', { startsWith: '가' });
                  show('b', { startsWith: '나', maxLength: 3 });
                  show('c', { startsWith: '다' });
                  show('d', { startsWith: 'A' });
                  show('e', { startsWith: '가나' });
                  show('f', { startsWith: '가', maxLength: 1 });
                  show('g');
                  show('h', { startsWith: '라' });
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\"}");
            // 한글 음절이 아닌 첫 글자는 사전을 부르지 않고 null, 잘못된 값은 TypeError, 플랫폼이 바로 거절하면 Error
            assertThat(r.calls).containsExactly(
                    "randomNoun 1 가 100",
                    "randomNoun 2 나 3",
                    "randomNoun 3 다 100",
                    "message u1 d null",
                    "message u1 e TypeError: startsWith 는 한 글자여야 합니다",
                    "message u1 f TypeError: maxLength 는 2~100 사이의 정수여야 합니다",
                    "message u1 g TypeError: randomNoun 에는 { startsWith, maxLength } 를 넘겨야 합니다",
                    "message u1 h Error: 동시에 확인할 수 있는 단어 수(20)를 넘었습니다");

            // 결과가 순서를 바꿔 와도 각자 자기 결과를 받는다. 고를 단어가 없으면 null
            s.dispatch("randomNoun", "{\"id\":3,\"error\":\"사전 서비스에 연결할 수 없습니다\"}");
            s.dispatch("randomNoun", "{\"id\":2}");
            s.dispatch("randomNoun", "{\"id\":1,\"word\":\"가방\"}");
        }
        assertThat(r.calls).endsWith("message u1 c Error: 사전 서비스에 연결할 수 없습니다", "message u1 b null", "message u1 a 가방");
    }

    @Test
    void 끝말잇기_샘플_혼자면_봇이_사전에서_고른_단어로_대결한다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("word-chain", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            chat(s, "u1", "!시작");
            assertThat(r.calls).anyMatch(c -> c.startsWith("teleport u1 ")).anyMatch(c -> c.matches("setPart \\S+ text \"🤖 봇\""));
            assertThat(r.calls).anyMatch(c -> c.matches("setPart \\S+ text \"아무 단어로 시작!\\\\n철수 차례 · 20초\""));

            chat(s, "u1", "사과");
            assertThat(r.calls.getLast()).doesNotStartWith("message"); // 사전을 확인하는 중
            assertThat(r.calls).contains("noun 1 사과");
            s.dispatch("noun", "{\"id\":1,\"noun\":true}");
            assertThat(r.calls).contains("broadcast 철수: 사과");

            // 봇 차례: after(1.5)가 울리면 '과'로 시작하는 명사를 사전에서 고른다. 이미 쓴 단어가 나오면 다시 고른다
            fireTimers(s, r, 1500);
            assertThat(r.calls.getLast()).isEqualTo("randomNoun 2 과 100");
            s.dispatch("randomNoun", "{\"id\":2,\"word\":\"사과\"}");
            assertThat(r.calls.getLast()).isEqualTo("randomNoun 3 과 100");
            s.dispatch("randomNoun", "{\"id\":3,\"word\":\"과자\"}");
            assertThat(r.calls).contains("broadcast 🤖 봇: 과자");

            // 내 차례에 끝말이 안 맞으면 v1과 같은 문구로 거절하고 사전은 부르지 않는다
            chat(s, "u1", "바나나");
            assertThat(r.calls.getLast()).isEqualTo("message u1 '자'(으)로 시작하는 단어를 입력해 주세요.");
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 끝말잇기_샘플_봇은_쓴_단어가_여러_번_나와도_남은_단어를_찾아_낸다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("word-chain", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            chat(s, "u1", "!시작");
            chat(s, "u1", "사과");
            s.dispatch("noun", "{\"id\":1,\"noun\":true}");

            fireTimers(s, r, 1500);
            // 쓴 단어가 아홉 번 나와도 포기하지 않고, 열 번째에 나온 새 단어를 낸다
            for (int id = 2; id <= 10; id++) s.dispatch("randomNoun", "{\"id\":" + id + ",\"word\":\"사과\"}");
            assertThat(r.calls.getLast()).isEqualTo("randomNoun 11 과 100");
            s.dispatch("randomNoun", "{\"id\":11,\"word\":\"과자\"}");
            assertThat(r.calls).contains("broadcast 🤖 봇: 과자").noneMatch(c -> c.contains("탈락"));
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 끝말잇기_샘플_봇이_고르는_동안에도_시간은_흘러_사전이_답하지_않으면_20초_뒤에_진다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("word-chain", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            chat(s, "u1", "!시작");
            int tick = r.calls.stream().filter(c -> c.matches("timer \\d+ 1000 true")).map(c -> Integer.parseInt(c.split(" ")[1])).findFirst().orElseThrow();
            chat(s, "u1", "사과");
            s.dispatch("noun", "{\"id\":1,\"noun\":true}");

            fireTimers(s, r, 1500);
            assertThat(r.calls.getLast()).isEqualTo("randomNoun 2 과 100");
            // 사전이 답하지 않아도 봇 차례 시간은 흐른다
            for (int i = 0; i < 20; i++) s.dispatch("timer", "{\"id\":" + tick + "}");
            assertThat(r.calls).contains("broadcast 🤖 봇 탈락! (시간 초과)", "stat u1 승리 1");

            // 늦게 온 결과는 무시한다
            r.calls.clear();
            s.dispatch("randomNoun", "{\"id\":2,\"word\":\"과자\"}");
            assertThat(r.calls).noneMatch(c -> c.startsWith("broadcast") || c.startsWith("randomNoun"));
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 끝말잇기_샘플_봇은_사전이_안_되면_다시_고르고_이을_단어가_없으면_진다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("word-chain", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            chat(s, "u1", "!시작");
            chat(s, "u1", "사과");
            s.dispatch("noun", "{\"id\":1,\"noun\":true}");

            fireTimers(s, r, 1500);
            s.dispatch("randomNoun", "{\"id\":2,\"error\":\"사전 서비스에 연결할 수 없습니다\"}");
            assertThat(r.calls).noneMatch(c -> c.contains("탈락"));

            fireTimers(s, r, 2000); // 잠깐 뒤 다시 고른다
            assertThat(r.calls.getLast()).isEqualTo("randomNoun 3 과 100");
            s.dispatch("randomNoun", "{\"id\":3}"); // '과'로 시작하는 명사가 없다
            assertThat(r.calls).contains("broadcast 🤖 봇 탈락! (이을 단어를 못 찾음)", "stat u1 승리 1");
            assertThat(r.store).containsEntry("wins:철수", "1");
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 끝말잇기_샘플_여러_명이_v1과_같은_규칙으로_하고_20초_안에_못_내면_탈락한다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("word-chain", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            chat(s, "u1", "!시작");
            assertThat(r.calls).noneMatch(c -> c.contains("🤖"));
            int tick = r.calls.stream().filter(c -> c.matches("timer \\d+ 1000 true")).map(c -> Integer.parseInt(c.split(" ")[1])).findFirst().orElseThrow();
            r.calls.clear();

            chat(s, "u2", "사과"); // 차례가 아니면 단어로 보지 않는다
            chat(s, "u1", "ㅋㅋ"); // 한글 음절이 아닌 채팅은 그냥 채팅이다
            assertThat(r.calls).isEmpty();

            chat(s, "u1", "사");
            assertThat(r.calls.getLast()).isEqualTo("message u1 단어는 2글자 이상이어야 합니다.");
            chat(s, "u1", "노력");
            s.dispatch("noun", "{\"id\":1,\"noun\":true}");
            assertThat(r.calls).contains("broadcast 철수: 노력");

            // 두음법칙: '력' 뒤에는 '력'이나 '역'
            chat(s, "u2", "바다");
            assertThat(r.calls.getLast()).isEqualTo("message u2 '력' 또는 '역'(으)로 시작하는 단어를 입력해 주세요.");
            // 사전이 안 되면 틀렸다고 하지 않고 다시 내게 한다
            chat(s, "u2", "역사");
            s.dispatch("noun", "{\"id\":2,\"error\":\"사전 서비스에 연결할 수 없습니다\"}");
            assertThat(r.calls).contains("message u2 사전 확인 실패: 사전 서비스에 연결할 수 없습니다 (다시 입력하세요)");
            chat(s, "u2", "역사");
            s.dispatch("noun", "{\"id\":3,\"noun\":false}");
            assertThat(r.calls).contains("message u2 사전에 없는 단어이거나 명사가 아닙니다.");
            chat(s, "u2", "역사");
            s.dispatch("noun", "{\"id\":4,\"noun\":true}");
            assertThat(r.calls).contains("broadcast 영희: 역사");

            chat(s, "u1", "사력");
            s.dispatch("noun", "{\"id\":5,\"noun\":true}");
            chat(s, "u2", "역사");
            assertThat(r.calls.getLast()).isEqualTo("message u2 이번 대전에서 이미 사용한 단어입니다.");

            // 20초 동안 못 내면 탈락하고, 남은 한 사람이 이긴다
            for (int i = 0; i < 19; i++) s.dispatch("timer", "{\"id\":" + tick + "}");
            assertThat(r.calls).noneMatch(c -> c.contains("탈락"));
            s.dispatch("timer", "{\"id\":" + tick + "}");
            assertThat(r.calls).contains("broadcast 영희 탈락! (시간 초과)", "stat u1 승리 1");
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    private static void chat(ServerScript s, String playerId, String text) {
        s.dispatch("chat", "{\"playerId\":\"" + playerId + "\",\"text\":\"" + text + "\"}");
    }

    /** 그 시간으로 맞춘 한 번짜리 타이머(after)를 모두 울린다. 이미 울린 타이머는 스크립트가 무시한다 */
    private static void fireTimers(ServerScript s, Recorder r, long ms) {
        List<Integer> ids = r.calls.stream().filter(c -> c.startsWith("timer ") && c.endsWith(" " + ms + " false"))
                .map(c -> Integer.parseInt(c.split(" ")[1])).toList();
        for (int id : ids) s.dispatch("timer", "{\"id\":" + id + "}");
    }

    /** 스크립트에서 식 하나를 계산해 JSON 으로 돌려받는다. 오류면 "TypeError: ..." */
    private static String eval(String expression) {
        Recorder r = new Recorder();
        String code = "try { print(JSON.stringify(" + expression + ")); } catch (e) { print(String(e)); }";
        try (ServerScript s = new ServerScript(code, List.of(), PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        return r.calls.getLast().replaceFirst("^log info ", "");
    }

    @Test
    void 블록_모양은_정해진_값만_받는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const part = workspace.find('Lava');
                part.shape = 'Ball';
                for (const bad of ['ball', null, 'constructor'])
                  try { part.shape = bad; } catch (e) { print(e.message); }
                print(part.shape);
                """, List.of(), PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        String error = "log info shape 는 'Block', 'Ball', 'Cylinder' 중 하나여야 합니다";
        assertThat(r.calls).containsExactly("setPart a shape \"Ball\"", error, error, error, "log info Ball");
    }

    @Test
    void 블록_순서는_범위_안의_정수만_받는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                const part = workspace.find('Lava');
                part.layer = -10;
                for (const bad of [11, -11, 0.5, '1', null, NaN])
                  try { part.layer = bad; } catch (e) { print(e instanceof TypeError ? e.message : 'x'); }
                print(part.layer);
                """, List.of(), PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        String error = "log info layer 는 -10~10 정수여야 합니다";
        assertThat(r.calls).containsExactly("setPart a layer -10", error, error, error, error, error, error, "log info -10");
    }

    @Test
    void korean_두음법칙은_v1과_같다() {
        assertThat(eval("korean.allowedFirstChars('력')")).isEqualTo("[\"력\",\"역\"]");
        assertThat(eval("korean.allowedFirstChars('사과')")).isEqualTo("[\"과\"]");
        assertThat(eval("korean.canFollow('력', '역')")).isEqualTo("true");
        assertThat(eval("korean.canFollow('노력', '역사')")).isEqualTo("true");
        assertThat(eval("korean.canFollow('역', '력')")).isEqualTo("false"); // 반대 방향은 안 된다
        assertThat(eval("korean.canFollow('사과', '바나나')")).isEqualTo("false");

        // 두음법칙이 걸리는 글자는 모두 ㄴ·ㄹ로 시작한다. 받침 없는 글자를 전부 v1 결과와 견준다
        for (char start : new char[]{'나', '라'}) {
            for (int jung = 0; jung < 21; jung++) {
                char last = (char) (start + jung * 28);
                String expected = DueumRule.allowedFirstChars(last).stream()
                        .map(c -> "\"" + c + "\"").collect(Collectors.joining(",", "[", "]"));
                assertThat(eval("korean.allowedFirstChars('" + last + "')")).isEqualTo(expected);
            }
        }
    }

    @Test
    void korean_초성() {
        assertThat(eval("korean.chosung('사과')")).isEqualTo("\"ㅅㄱ\"");
        assertThat(eval("korean.chosung('떡볶이 2인분')")).isEqualTo("\"ㄸㅂㅇ 2ㅇㅂ\"");
    }

    @Test
    void korean_잘못된_값은_이유를_알려_준다() {
        assertThat(eval("korean.chosung(undefined)")).startsWith("TypeError: 단어 은(는) 빈 문자열이 아닌");
        assertThat(eval("korean.canFollow('사과', '')")).startsWith("TypeError: ");
        assertThat(eval("korean.chosung('가'.repeat(101))")).isEqualTo("TypeError: 단어 은(는) 100자까지입니다");
        assertThat(eval("korean.allowedFirstChars('사과🍎')")).isEqualTo("[\"🍎\"]");
    }

    @Test
    void 단어장_저장은_결과를_기다렸다가_이어서_실행된다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onChat(async (player, text) => {
                  const { ok, reason } = await player.saveToVocabulary(text);
                  player.message(ok ? '저장됨' : reason);
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\"}");
            s.dispatch("join", "{\"id\":\"g1\",\"name\":\"게스트\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"사과\"}");
            s.dispatch("chat", "{\"playerId\":\"g1\",\"text\":\"과자\"}");
            assertThat(r.calls).containsExactly("vocabulary 1 u1 사과", "vocabulary 2 g1 과자");

            // 결과가 순서를 바꿔 와도 각자 자기 결과를 받는다
            s.dispatch("vocabulary", "{\"id\":2,\"error\":\"로그인이 필요합니다\"}");
            s.dispatch("vocabulary", "{\"id\":1}");
        }
        assertThat(r.calls).endsWith("message g1 로그인이 필요합니다", "message u1 저장됨");
    }

    @Test
    void korean_명사_확인은_결과를_기다렸다가_이어서_실행되고_확인하지_못하면_예외가_난다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onChat(async (player, text) => {
                  try {
                    player.message(text + ' ' + await korean.isNoun(text));
                  } catch (e) {
                    player.message(text + ' 오류: ' + e.message);
                  }
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"사과\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"뷁뷁\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"장애\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"거절\"}");
            assertThat(r.calls).containsExactly("noun 1 사과", "noun 2 뷁뷁", "noun 3 장애", "message u1 거절 오류: 동시에 확인할 수 있는 단어 수(20)를 넘었습니다");

            // 결과가 순서를 바꿔 와도 각자 자기 결과를 받는다
            s.dispatch("noun", "{\"id\":3,\"error\":\"사전 서비스에 연결할 수 없습니다\"}");
            s.dispatch("noun", "{\"id\":2,\"noun\":false}");
            s.dispatch("noun", "{\"id\":1,\"noun\":true}");
            // 이미 받은 결과가 또 와도 무시한다
            s.dispatch("noun", "{\"id\":1,\"noun\":false}");
        }
        assertThat(r.calls).endsWith("message u1 장애 오류: 사전 서비스에 연결할 수 없습니다", "message u1 뷁뷁 false", "message u1 사과 true");
    }

    @Test
    void korean_명사_확인에_잘못된_값을_넘기면_예외가_난다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin(async (player) => {
                  for (const word of [undefined, '', '가'.repeat(101)]) {
                    try { await korean.isNoun(word); } catch (e) { player.message(e.name); }
                  }
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\"}");
        }
        assertThat(r.calls).containsExactly("message u1 TypeError", "message u1 TypeError", "message u1 TypeError");
    }

    @Test
    void market_요청만으로는_사지지_않고_구매_알림이_와야_가진다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onChat((p) => {
                  const { ok, reason } = market.prompt(p, 'CHECKPOINT');
                  p.message((ok ? '창 띄움' : reason) + ' / ' + p.owns('CHECKPOINT'));
                });
                players.onPurchase((p, code) => p.message('구매 ' + code + ' ' + p.owns(code)));
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\",\"owned\":[]}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}");
            assertThat(r.calls).containsExactly("prompt u1 CHECKPOINT", "message u1 창 띄움 / false");

            r.calls.clear();
            s.dispatch("purchase", "{\"playerId\":\"u1\",\"code\":\"CHECKPOINT\"}");
            s.dispatch("purchase", "{\"playerId\":\"u1\",\"code\":\"CHECKPOINT\"}"); // 같은 알림이 또 와도 한 번만
            s.dispatch("purchase", "{\"playerId\":\"none\",\"code\":\"CHECKPOINT\"}"); // 그 사이 나간 플레이어
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"c\"}");
        }
        assertThat(r.calls).containsExactly("message u1 구매 CHECKPOINT true", "message u1 이미 가진 상품입니다 / true");
    }

    @Test
    void market_예전에_산_상품은_들어올_때부터_가지고_있다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("players.onJoin((p) => p.message(p.owns('CHECKPOINT')));", List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\",\"owned\":[\"CHECKPOINT\"]}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"b\"}");
        }
        assertThat(r.calls).containsExactly("message u1 true", "message u2 false");
    }

    @Test
    void market_게스트와_등록되지_않은_상품() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onJoin((p) => p.message(market.prompt(p, 'CHECKPOINT').reason));
                players.onJoin((p) => market.prompt(p, 'OTHER_GAME_ITEM'));
                players.onJoin((p) => market.prompt({ id: p.id, online: true, owns: () => false }, 'CHECKPOINT'));
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"guest1\",\"name\":\"a\"}");
        }
        assertThat(r.calls).hasSize(3);
        assertThat(r.calls.get(0)).isEqualTo("message guest1 로그인이 필요합니다");
        assertThat(r.calls.get(1)).startsWith("log error Error: 이 게임에 등록되지 않은 상품입니다: OTHER_GAME_ITEM");
        assertThat(r.calls.get(2)).startsWith("log error TypeError: market.prompt");
    }

    @Test
    void market_등록된_상품인지_오류_없이_확인할_수_있다() {
        Recorder r = new Recorder() {
            @Override
            public boolean hasProduct(String code) { return code.equals("CHECKPOINT") || code.equals("3"); }
        };
        // 숫자 3은 market.prompt가 받지 않으므로 여기서도 false여야 한다
        try (ServerScript s = new ServerScript("""
                for (const code of ['CHECKPOINT', '3', 'OTHER_GAME_ITEM', undefined, 3]) broadcast(market.hasProduct(code));
                """, List.of(), PARTS, r)) {
            assertThat(r.calls).containsExactly(
                    "broadcast true", "broadcast true", "broadcast false", "broadcast false", "broadcast false");
        }
    }

    private static void touch(ServerScript s, String playerId, String partId) {
        s.dispatch("touch", "{\"playerId\":\"" + playerId + "\",\"partId\":\"" + partId + "\"}");
    }

    private static void pressR(ServerScript s, String playerId) {
        s.dispatch("key", "{\"playerId\":\"" + playerId + "\",\"key\":\"R\"}");
    }

    private static ServerScript fadeObby(Recorder r) {
        return sample("fade-obby", r);
    }

    private static ServerScript sample(String name, Recorder r) {
        JsonMapper json = JsonMapper.builder().build();
        GameSample sample = new GameSampleService(json).load(name);
        return new ServerScript(sample.place().script, sample.place().modules, json.writeValueAsString(sample.place().parts), r);
    }

    @Test
    void 점프맵_샘플_용암에_닿으면_자기_체크포인트로_돌아가고_안내는_한_번만_나온다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("lava-jump", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            touch(s, "u1", "checkpoint");
            assertThat(r.calls).contains("respawnPosition u1 [0,8.6,-66]").doesNotContain("respawnPosition u2 [0,8.6,-66]");
            r.calls.clear();
            for (String id : List.of("u1", "u1", "u2")) touch(s, id, "lava");
        }
        assertThat(r.calls).containsExactly(
                "respawn u1",
                "message u1 🔥 앗 뜨거워! 체크포인트에서 다시 시작해요",
                "respawn u1",
                "respawn u2",
                "message u2 🔥 앗 뜨거워! 처음부터 다시 시작해요");
    }

    @Test
    void 점프맵_샘플_골인하면_기록을_남기고_처음부터_다시_한다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("lava-jump", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"영희\"}");
            touch(s, "u1", "checkpoint");
            touch(s, "u1", "goal");
            touch(s, "u1", "goal"); // 골 위에서 또 닿아도 한 번만 센다
            assertThat(r.calls).filteredOn(c -> c.startsWith("broadcast 🎉 철수 님 골인!")).hasSize(1);
            assertThat(r.calls).anyMatch(c -> c.startsWith("stat u1 최고 기록(초) "))
                    .anyMatch(c -> c.startsWith("setPart record text \"서버 최고 기록\\n철수 "));
            assertThat(r.store.get("best")).contains("철수");

            // 기다리는 동안 R을 눌러도 체크포인트로 돌아가지 않는다
            pressR(s, "u1");
            assertThat(r.calls).doesNotContain("respawn u1");

            // 기다리는 동안 나간 사람은 건너뛰고, 남은 사람은 체크포인트 없이 처음부터
            r.calls.removeIf(c -> c.startsWith("respawnPosition"));
            touch(s, "u2", "goal");
            s.dispatch("leave", "{\"id\":\"u2\"}");
            r.timerIds().forEach(id -> s.dispatch("timer", "{\"id\":" + id + "}"));
            assertThat(r.calls).containsSubsequence("respawnPosition u1 null", "respawn u1").doesNotContain("respawn u2")
                    .noneMatch(c -> c.startsWith("log error"));
            // 화면 글자: 시작 → 체크포인트 → 골인 → 새 판. 골인 글자가 새 판까지 남지 않는다
            List<String> texts = r.calls.stream().filter(c -> c.startsWith("screenText u1 ")).toList();
            assertThat(texts).hasSize(4);
            assertThat(texts.get(1)).contains("체크포인트 통과");
            assertThat(texts.get(2)).contains("골인!");
            assertThat(texts.get(3)).contains("처음으로 돌아가기").isEqualTo(texts.get(0));
            r.calls.clear();
            pressR(s, "u1"); // 새 판에서는 R이 다시 듣는다
            assertThat(r.calls).containsExactly("respawn u1");
            touch(s, "u1", "goal"); // 새 판도 다시 골인할 수 있다
            assertThat(r.calls).anyMatch(c -> c.startsWith("broadcast 🎉 철수"));
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 샘플의_움직이는_발판은_두_자리를_오가고_끊기면_멈춘다() {
        Map<String, List<String>> movesByGame = Map.of(
                "lava-jump", List.of("move moving-step [4,10,-105.5] 2.0", "move moving-step [-4,10,-105.5] 2.0"),
                "coin-jump-2d", List.of("move lift [17,9,0] 2.5", "move lift [17,1,0] 2.5"));
        movesByGame.forEach((game, moves) -> {
            String partId = moves.getFirst().split(" ")[1];
            Recorder r = new Recorder();
            JsonMapper json = JsonMapper.builder().build();
            GameSample sample = new GameSampleService(json).load(game);
            String script = sample.place().script + "\nplayers.onChat(() => workspace.parts().find((p) => p.id === '" + partId + "').position = [0, 0, 0]);";
            try (ServerScript s = new ServerScript(script, sample.place().modules, json.writeValueAsString(sample.place().parts), r)) {
                s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
                for (int i = 0; i < 2; i++) s.dispatch("moved", "{\"ids\":[\"" + partId + "\"]}");
                assertThat(r.calls).filteredOn(c -> c.startsWith("move "))
                        .containsExactly(moves.get(0), moves.get(1), moves.get(0));
                r.calls.clear();
                s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"멈춰\"}"); // 가는 도중에 자리를 바꾼다
            }
            assertThat(r.calls).containsExactly("setPart " + partId + " position [0,0,0]");
        });
    }

    @Test
    void 코인_샘플_다시_생긴_코인도_공_모양이다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("coin-jump-2d", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            touch(s, "u1", "c1");
            r.timerIds().forEach(id -> s.dispatch("timer", "{\"id\":" + id + "}"));
        }
        assertThat(r.calls).contains("destroy c1")
                .anyMatch(c -> c.startsWith("create ") && c.contains("\"shape\":\"Ball\"") && c.contains("[-14,1.5,0]"));
    }

    @Test
    void 점프맵_샘플_골인할_때마다_다른_방의_새_기록도_전광판에_쓴다() {
        Recorder r = new Recorder();
        try (ServerScript s = sample("lava-jump", r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            r.store.put("best", "{\"name\":\"영희\",\"seconds\":-1}"); // 다른 방에서 저장했다. 철수는 깰 수 없다
            touch(s, "u1", "goal");
        }
        assertThat(r.calls).contains("setPart record text \"서버 최고 기록\\n영희 -1초\"")
                .noneMatch(c -> c.startsWith("broadcast 🏆"));
    }

    @Test
    void 점프맵_샘플_전광판을_지웠거나_기록을_저장하지_못해도_다시_시작한다() {
        JsonMapper json = JsonMapper.builder().build();
        GameSample sample = new GameSampleService(json).load("lava-jump");
        List<Part> withoutSign = sample.place().parts.stream().filter(p -> !p.name.equals("RecordSign")).toList();
        for (String storeError : Arrays.asList(null, "저장이 밀렸습니다")) {
            Recorder r = new Recorder() {
                @Override
                public String storeSet(String key, String v) { return storeError == null ? super.storeSet(key, v) : storeError; }
            };
            try (ServerScript s = new ServerScript(sample.place().script, sample.place().modules, json.writeValueAsString(withoutSign), r)) {
                s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
                touch(s, "u1", "goal");
                assertThat(r.calls).filteredOn(c -> c.startsWith("log error")).hasSize(storeError == null ? 0 : 1);
                r.timerIds().forEach(id -> s.dispatch("timer", "{\"id\":" + id + "}"));
            }
            assertThat(r.calls).contains("respawn u1");
        }
    }

    @Test
    void 체크포인트_샘플_이용권을_사면_체크포인트로_돌아간다() {
        Recorder r = new Recorder();
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"memberId\":7,\"name\":\"철수\"}");

            // 사기 전: 체크포인트를 밟아도 처음으로
            touch(s, "u1", "checkpoint");
            touch(s, "u1", "lava-floor");
            assertThat(r.calls).contains("respawn u1").noneMatch(c -> c.startsWith("teleport"));

            touch(s, "u1", "shop");
            assertThat(r.calls).contains("prompt u1 CHECKPOINT");
            r.calls.clear();
            touch(s, "u1", "lava-bar");
            assertThat(r.calls).contains("respawn u1"); // 창만 띄우고 사지 않았으면 그대로

            // 산 뒤: 이미 밟아 둔 체크포인트로. 또 밟으라고 안내하지 않는다
            s.dispatch("purchase", "{\"playerId\":\"u1\",\"code\":\"CHECKPOINT\"}");
            assertThat(r.calls).contains("message u1 체크포인트 이용권을 샀어요! 이제 떨어져도 체크포인트에서 다시 시작해요");
            r.calls.clear();
            touch(s, "u1", "lava-bar");
            assertThat(r.calls).contains("teleport u1 [0,7.6,-59]").doesNotContain("respawn u1");

            // 골인하면 새 판은 처음부터
            touch(s, "u1", "goal");
            assertThat(r.store).containsOnlyKeys("clears:7"); // 이름이 아니라 회원 번호로 저장한다
            r.calls.clear();
            touch(s, "u1", "lava-floor");
            assertThat(r.calls).contains("respawn u1").noneMatch(c -> c.startsWith("teleport"));

            // 이름이 바뀌어도 같은 회원이면 클리어 횟수를 이어 보여 준다
            s.dispatch("join", "{\"id\":\"u2\",\"memberId\":7,\"name\":\"영희\"}");
            assertThat(r.calls).contains("stat u2 클리어 1");
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
    }

    @Test
    void 체크포인트_샘플_기록을_저장하지_못해도_골인을_알리고_처음부터_다시_한다() {
        Recorder r = new Recorder() {
            @Override
            public String storeSet(String key, String v) { return "저장소 키 개수 한도(1000)를 넘었습니다"; }
        };
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"memberId\":7,\"name\":\"철수\"}");
            touch(s, "u1", "goal");
        }
        assertThat(r.calls).contains("stat u1 클리어 1", "broadcast 🎉 철수 님 골인! (누적 1회)", "respawn u1");
        assertThat(r.calls).filteredOn(c -> c.startsWith("log error")).hasSize(1); // 저장 실패는 제작자가 볼 수 있게 남긴다
    }

    @Test
    void 체크포인트_샘플_예전에_산_사람도_적용되고_남에게는_적용되지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\",\"owned\":[\"CHECKPOINT\"]}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"b\"}");
            touch(s, "u1", "lava-floor"); // 아직 체크포인트를 안 밟았으면 처음으로
            assertThat(r.calls).contains("respawn u1");
            r.calls.clear();
            for (String id : List.of("u1", "u2")) {
                touch(s, id, "checkpoint");
                touch(s, id, "lava-floor");
            }
        }
        assertThat(r.calls).contains("teleport u1 [0,7.6,-59]", "respawn u2").doesNotContain("respawn u1");
    }

    @Test
    void 체크포인트_샘플_밟기_전에_사면_밟으라고_알리고_다시_들어오면_새_판이다() {
        Recorder r = new Recorder();
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            s.dispatch("purchase", "{\"playerId\":\"u1\",\"code\":\"CHECKPOINT\"}");
            assertThat(r.calls).contains("message u1 체크포인트 이용권을 샀어요! 다리 앞 파란 발판을 밟으면 거기서 다시 시작해요");
            touch(s, "u1", "checkpoint");
            s.dispatch("leave", "{\"id\":\"u1\"}");

            // 다시 들어오면 이용권은 남아 있지만 체크포인트는 다시 밟아야 한다
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"a\",\"owned\":[\"CHECKPOINT\"]}");
            touch(s, "u2", "lava-floor");
            assertThat(r.calls).contains("respawn u2").noneMatch(c -> c.startsWith("teleport"));
            touch(s, "u2", "checkpoint");
            touch(s, "u2", "lava-floor");
            assertThat(r.calls).contains("teleport u2 [0,7.6,-59]");
        }
    }

    @Test
    void 체크포인트_샘플_구매_창을_못_띄우면_이유를_알린다() {
        Recorder r = new Recorder();
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"guest1\",\"name\":\"a\"}");
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"b\",\"owned\":[\"CHECKPOINT\"]}");
            s.dispatch("join", "{\"id\":\"u2\",\"name\":\"c\"}");
            r.calls.clear();
            for (String id : List.of("guest1", "u1", "u2")) touch(s, id, "shop");
        }
        assertThat(r.calls).containsExactly(
                "message guest1 로그인이 필요합니다",
                "message u1 이미 가진 상품입니다",
                "prompt u2 CHECKPOINT");
    }

    @Test
    void 체크포인트_샘플_상품을_등록하지_않아도_게임은_돌아간다() {
        Recorder r = new Recorder() {
            @Override
            public boolean hasProduct(String code) { return false; }
        };
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            touch(s, "u1", "shop");
            touch(s, "u1", "goal");
        }
        assertThat(r.calls)
                .contains("setPart shop-sign text \"체크포인트 이용권\\n준비 중\"", "message u1 아직 판매를 준비하고 있어요", "stat u1 클리어 1")
                .noneMatch(c -> c.startsWith("prompt") || c.startsWith("log error"));
    }

    @Test
    void 단어장에_잘못된_단어를_저장해도_예외가_아니라_결과로_알린다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onChat(async (player, text) => {
                  for (const word of [text.split(' ')[1], '', 3, '가'.repeat(101)]) {
                    const { ok, reason } = await player.saveToVocabulary(word);
                    player.message(ok + ' ' + reason);
                  }
                  player.setStat('점수', 1);
                });
                """, List.of(), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"사과\"}");
        }
        String empty = "message u1 false 단어 은(는) 빈 문자열이 아닌 문자열이어야 합니다";
        assertThat(r.calls).containsExactly(empty, empty, empty, "message u1 false 단어 은(는) 100자까지입니다", "stat u1 점수 1");
    }

    @Test
    void 문법_검사() {
        assertThat(ServerScript.checkSyntax("let a = 1;", List.of(new ScriptModule("shop", "return 1; // 끝")))).isNull();
        assertThat(ServerScript.checkSyntax("let a = ;", List.of())).contains("(server.js:1)");
        assertThat(ServerScript.checkSyntax("", List.of(new ScriptModule("shop", "let a = 1;\nlet b = ;")))).contains("(shop.js:2)");
    }

    @Test
    void 모듈의_문법_오류에_감싼_코드가_보이지_않는다() {
        assertThat(ServerScript.checkSyntax("", List.of(new ScriptModule("shop", "let a = ;"))))
                .isEqualTo("SyntaxError: Expected an operand but found ; (shop.js:1)");
        for (String code : List.of("function a() {\n  print(1);\nreturn { a };", "if (true) {\n}\nprint(1); }", "\n\nprint(`안녕);"))
            assertThat(ServerScript.checkSyntax("", List.of(new ScriptModule("shop", code))))
                    .isEqualTo("SyntaxError: 괄호나 따옴표를 닫지 않았거나 짝이 맞지 않습니다 (shop.js:3)");
    }

    /** 즉시 실행 함수로 감싼 server.js 를 모듈로 착각하면 엉뚱한 안내와 줄 번호가 나온다 */
    @Test
    void 함수로_감싼_server_js의_문법_오류도_그대로_알려_준다() {
        assertThat(ServerScript.checkSyntax("(function () {\nlet a = ; })();", List.of()))
                .isEqualTo("SyntaxError: Expected an operand but found ; (server.js:2)");
    }

    /** 게임을 시작해야 나는 오류라 미리 알려 주지 않으면 깨진 게임이 발행된다 */
    @Test
    void 플랫폼과_같은_이름을_선언했는지_실행하지_않고_검사한다() {
        for (String code : List.of("const market = 1;", "let players;", "function print() {}", "class require {}", "var market = 1;"))
            assertThat(ServerScript.checkSyntax("\n" + code, List.of())).as(code).contains("플랫폼이 쓰는 이름").contains("\"" + code.split("\\W")[1] + "\"").endsWith("(server.js)");

        String fine = "'use strict'; { const market = 1; } var mine = 1; function hello(players) { var market = 1; } while (true) {}";
        assertThat(ServerScript.checkSyntax(fine, List.of(new ScriptModule("shop", "const market = 1;")))).isNull();
    }

    @Test
    void 모듈의_this로_플랫폼_내부_기록을_볼_수_없다() {
        assertThat(run("require('shop');", new ScriptModule("shop", "print(this === globalThis);"))).containsExactly("log info true");
    }

    /** server.js 와 모듈을 실행하고 남은 기록 */
    static List<String> run(String code, ScriptModule... modules) {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript(code, List.of(modules), PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
        }
        return r.calls;
    }

    @Test
    void 모듈은_처음_부를_때_한_번만_실행하고_변수가_따로다() {
        ScriptModule shop = new ScriptModule("상점", """
                const price = 10;
                print('상점 준비');
                return { open: (player) => player.message('가격 ' + price) };
                """);
        assertThat(run("""
                const price = 1;
                const shop = require('상점');
                print(shop === require('./상점.js'), price);
                players.onJoin((p) => shop.open(p));
                """, shop, new ScriptModule("unused", "print('부르지 않음');")))
                .containsExactly("log info 상점 준비", "log info true 1", "message u1 가격 10");
    }

    @Test
    void 없는_모듈과_서로_부르는_모듈은_이유를_알려_준다() {
        assertThat(run("\nrequire('shop');")).containsExactly("log error 스크립트 시작 중 오류: Error: 없는 모듈입니다: shop (server.js:2)");
        assertThat(run("require('a');", new ScriptModule("a", "return require('b');"), new ScriptModule("b", "return require('a');")))
                .containsExactly("log error 스크립트 시작 중 오류: Error: 모듈이 서로를 불러오고 있습니다: a → b → a (b.js:1)");
    }

    @Test
    void 모듈에서_난_오류는_모듈의_이름과_줄을_알려_준다() {
        ScriptModule shop = new ScriptModule("shop", """
                return {
                  open() { nope(); },
                  move() { workspace.find('Lava').position = 1; },
                };
                """);
        assertThat(run("""
                const shop = require('shop');
                players.onJoin(() => shop.open());
                players.onJoin(() => shop.move());
                """, shop)).containsExactly(
                "log error ReferenceError: nope is not defined (shop.js:2)",
                "log error TypeError: position 은 [x, y, z] 숫자 배열이어야 합니다 (shop.js:3)");
    }

    @Test
    void Node_방식으로_쓴_모듈에는_return을_쓰라고_알려_준다() {
        for (String code : List.of("module.exports = { a: 1 };", "exports.a = 1;")) {
            String name = code.split("\\W")[0];
            String expected = "ReferenceError: " + name + " is not defined. 다른 파일에서 쓸 값은 return 으로 돌려주세요 (shop.js:2)";
            ScriptModule shop = new ScriptModule("shop", "\n" + code);
            assertThat(run("require('shop');", shop)).containsExactly("log error 스크립트 시작 중 오류: " + expected);
            assertThat(run("players.onJoin(() => require('shop'));", shop)).containsExactly("log error " + expected);
        }
    }

    @Test
    void 오류가_난_모듈은_다시_실행하지_않는다() {
        assertThat(run("""
                for (let i = 0; i < 2; i++) try { require('shop'); } catch (e) { print(e.message); }
                """, new ScriptModule("shop", "print('실행'); throw new Error('고장');")))
                .containsExactly("log info 실행", "log info 고장", "log info 오류가 난 모듈입니다: shop");
    }

    @Test
    void 모듈을_감싼_함수를_벗어나도_없앤_기능을_되찾을_수_없다() {
        assertThat(run("print(globalThis.stolen);",
                new ScriptModule("a", "}); globalThis.stolen = typeof Proxy + typeof load; (function () {")))
                .containsExactly("log info undefinedundefined");
    }
}
