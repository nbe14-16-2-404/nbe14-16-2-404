package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 플레이어의 속도·모습·화면 글자·되살아나기 */
class PlaySocketPlayerTest extends PlaySocketTestBase {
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
}
