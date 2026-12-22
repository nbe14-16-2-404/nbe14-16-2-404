package com.back.domain.play.script;

import static org.assertj.core.api.Assertions.assertThat;

import com.back.domain.play.game.sample.GameSample;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.standard.util.DueumRule;
import java.util.ArrayList;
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
        public String playerPosition(String id) { return "[1,2,3]"; }
        public void respawn(String id) { calls.add("respawn " + id); }
        public void message(String id, String text) { calls.add("message " + id + " " + text); }
        public void broadcast(String text) { calls.add("broadcast " + text); }
        public void setStat(String id, String key, String v) { calls.add("stat " + id + " " + key + " " + v); }
        public void setTimer(int id, double ms, boolean repeat) { calls.add("timer " + id + " " + (long) ms + " " + repeat); }
        public void clearTimer(int id) { calls.add("clearTimer " + id); }
        public String storeGet(String key) { return store.get(key); }
        public String storeSet(String key, String v) { store.put(key, v); return null; }
        public void log(String level, String text) { calls.add("log " + level + " " + text); }
        public void teleportPlayer(String id, String pos) { calls.add("teleport " + id + " " + pos); }
        public boolean hasSecret(String name) { return false; }
        public String fetch(int id, String url, String opts) { calls.add("fetch " + id + " " + url + " " + opts); return null; }

        public void saveToVocabulary(int id, String playerId, String word) { calls.add("vocabulary " + id + " " + playerId + " " + word); }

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
                """, PARTS, r)) {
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
    void Java와_호스트_객체에_접근할_수_없다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                print(typeof Java, typeof Polyglot, typeof host, typeof load);
                """, PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        assertThat(r.calls).containsExactly("log info undefined undefined undefined undefined");
    }

    @Test
    void 무한_루프는_스크립트만_멈춘다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("players.onJoin(() => { while (true) {} });", PARTS, r)) {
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
                "new Array(3e7).fill(1.5);")) {
            Recorder r = new Recorder();
            try (ServerScript s = new ServerScript("players.onJoin(() => { " + code + " });", PARTS, r)) {
                s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
                assertThat(s.isDead()).as(code).isTrue();
                s.dispatch("join", "{\"id\":\"u2\",\"name\":\"b\"}"); // 멈춘 뒤에는 무시
            }
            assertThat(r.calls).as(code).hasSize(1);
            assertThat(r.calls.getFirst()).startsWith("log error 스크립트가 메모리를 너무 많이");
        }
    }

    @Test
    void 이벤트마다_조금씩_쓰는_것은_합이_커도_멈추지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("players.onChat(() => { new Array(1e6).fill(1.5); });", PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            for (int i = 0; i < 30; i++) s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}"); // 한 번에 약 24MB, 모두 700MB
            assertThat(r.calls).isEmpty(); // 멈췄으면 이유가 여기에 남는다
            assertThat(s.isDead()).isFalse();
        }
    }

    @Test
    void 한_이벤트에서_쓰고_바로_버리는_정도로는_멈추지_않는다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript(
                "players.onChat(() => { for (let i = 0; i < 100; i++) new Array(1e5).fill(1); });", PARTS, r)) { // 약 40MB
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
                """, PARTS, r)) {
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
                """, PARTS, r)) {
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
                """, PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"a\"}");
            s.dispatch("fetch", "{\"id\":1,\"error\":\"허용되지 않은 도메인\"}");
        }
        assertThat(r.calls).last().isEqualTo("message u1 실패: 허용되지 않은 도메인");
    }

    @Test
    void 끝말잇기_샘플_혼자면_봇과_대결() throws Exception {
        String code;
        try (var in = getClass().getResourceAsStream("/play/samples/word-chain.server.js")) {
            code = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        String parts = """
                [{"id":"b","name":"Board","kind":"Part","position":[0,7,0],"size":[16,7,1],"color":"#2d3436","transparency":0,"canCollide":true,"text":""},
                 {"id":"p1","name":"Pad","kind":"Part","position":[0,0,5],"size":[4,1.5,4],"color":"#636e72","transparency":0,"canCollide":true,"text":""},
                 {"id":"p2","name":"Pad","kind":"Part","position":[5,0,5],"size":[4,1.5,4],"color":"#636e72","transparency":0,"canCollide":true,"text":""}]
                """;
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript(code, parts, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"!시작\"}");
            assertThat(r.calls).anyMatch(c -> c.startsWith("teleport u1 "));
            assertThat(r.calls).contains("setPart p2 text \"🤖 봇\"");

            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"사과\"}");
            assertThat(r.calls).contains("broadcast 철수: 사과");

            // 봇 차례: after(1.5) 타이머가 울리면 '과'로 시작하는 단어를 낸다
            for (int id : r.timerIds()) s.dispatch("timer", "{\"id\":" + id + "}");
            assertThat(r.calls).anyMatch(c -> c.startsWith("broadcast 🤖 봇: 과"));

            // 내 차례에 끝말이 안 맞으면 거절 메시지만
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"바나나\"}");
            assertThat(r.calls).last().asString().startsWith("message u1 ").contains("(으)로 시작해야 해요");
        }
    }

    /** 스크립트에서 식 하나를 계산해 JSON 으로 돌려받는다. 오류면 "TypeError: ..." */
    private static String eval(String expression) {
        Recorder r = new Recorder();
        String code = "try { print(JSON.stringify(" + expression + ")); } catch (e) { print(String(e)); }";
        try (ServerScript s = new ServerScript(code, PARTS, r)) {
            assertThat(s.isDead()).isFalse();
        }
        return r.calls.getLast().replaceFirst("^log info ", "");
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
                """, PARTS, r)) {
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
    void market_요청만으로는_사지지_않고_구매_알림이_와야_가진다() {
        Recorder r = new Recorder();
        try (ServerScript s = new ServerScript("""
                players.onChat((p) => {
                  const { ok, reason } = market.prompt(p, 'CHECKPOINT');
                  p.message((ok ? '창 띄움' : reason) + ' / ' + p.owns('CHECKPOINT'));
                });
                players.onPurchase((p, code) => p.message('구매 ' + code + ' ' + p.owns(code)));
                """, PARTS, r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"회원\",\"owned\":[]}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"a\"}");
            s.dispatch("chat", "{\"playerId\":\"u1\",\"text\":\"b\"}"); // 바로 또 띄우면 막는다
            assertThat(r.calls).containsExactly(
                    "prompt u1 CHECKPOINT", "message u1 창 띄움 / false", "message u1 구매 창을 너무 자주 띄웠습니다 / false");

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
        try (ServerScript s = new ServerScript("players.onJoin((p) => p.message(p.owns('CHECKPOINT')));", PARTS, r)) {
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
                """, PARTS, r)) {
            s.dispatch("join", "{\"id\":\"guest1\",\"name\":\"a\"}");
        }
        assertThat(r.calls).hasSize(3);
        assertThat(r.calls.get(0)).isEqualTo("message guest1 로그인이 필요합니다");
        assertThat(r.calls.get(1)).startsWith("log error Error: 이 게임에 등록되지 않은 상품입니다: OTHER_GAME_ITEM");
        assertThat(r.calls.get(2)).startsWith("log error TypeError: market.prompt");
    }

    private static void touch(ServerScript s, String playerId, String partId) {
        s.dispatch("touch", "{\"playerId\":\"" + playerId + "\",\"partId\":\"" + partId + "\"}");
    }

    private static ServerScript fadeObby(Recorder r) {
        JsonMapper json = JsonMapper.builder().build();
        GameSample sample = new GameSampleService(json).load("fade-obby");
        return new ServerScript(sample.place().script, json.writeValueAsString(sample.place().parts), r);
    }

    @Test
    void 체크포인트_샘플_이용권을_사면_체크포인트로_돌아간다() {
        Recorder r = new Recorder();
        try (ServerScript s = fadeObby(r)) {
            s.dispatch("join", "{\"id\":\"u1\",\"name\":\"철수\"}");

            // 사기 전: 체크포인트를 밟아도 처음으로
            touch(s, "u1", "checkpoint");
            touch(s, "u1", "lava-floor");
            assertThat(r.calls).contains("respawn u1").noneMatch(c -> c.startsWith("teleport"));

            touch(s, "u1", "shop");
            assertThat(r.calls).contains("prompt u1 CHECKPOINT");
            r.calls.clear();
            touch(s, "u1", "lava-bar");
            assertThat(r.calls).contains("respawn u1"); // 창만 띄우고 사지 않았으면 그대로

            // 산 뒤: 이미 밟아 둔 체크포인트로
            s.dispatch("purchase", "{\"playerId\":\"u1\",\"code\":\"CHECKPOINT\"}");
            r.calls.clear();
            touch(s, "u1", "lava-bar");
            assertThat(r.calls).contains("teleport u1 [0,7.6,-59]").doesNotContain("respawn u1");

            // 골인하면 새 판은 처음부터
            touch(s, "u1", "goal");
            r.calls.clear();
            touch(s, "u1", "lava-floor");
            assertThat(r.calls).contains("respawn u1").noneMatch(c -> c.startsWith("teleport"));
        }
        assertThat(r.calls).noneMatch(c -> c.startsWith("log error"));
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
    void 문법_검사() {
        assertThat(ServerScript.checkSyntax("let a = 1;")).isNull();
        assertThat(ServerScript.checkSyntax("let a = ;")).contains("server.js");
    }
}
