package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** 블록의 모양과 닿음, 천천히 옮기기, 발판 */
class PlaySocketBlockTest extends PlaySocketTestBase {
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
        privateRoomGrace(3000);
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
}
