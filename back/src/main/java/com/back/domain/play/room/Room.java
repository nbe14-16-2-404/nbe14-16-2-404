package com.back.domain.play.room;

import static com.back.domain.play.room.Geometry.distance;
import static com.back.domain.play.room.Geometry.overlaps;
import static com.back.domain.play.room.Geometry.sq;
import static com.back.domain.play.room.Geometry.vec;

import com.back.domain.play.datastore.DataStore;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.place.ScriptModule;
import com.back.domain.play.http.HttpGateway;
import com.back.domain.play.script.HostApi;
import com.back.domain.play.script.ServerScript;
import com.back.domain.play.vocabulary.PlayVocabularyService;
import com.back.domain.shop.product.entity.Product;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 게임 서버 하나 (로블록스에서 게임에 들어가면 배정되는 "서버 인스턴스").
 *
 * <p>설계 요점
 * <ul>
 *   <li><b>단일 스레드 루프</b>: 방의 모든 상태 변경은 loop 스레드 하나에서만 일어난다. 그래서 락이 필요 없고,
 *       GraalJS Context(스레드 안전하지 않음)도 안전하게 쓴다. 웹소켓 메시지도 loop 에 작업으로 넣어서 처리한다.</li>
 *   <li><b>서버 권위</b>: 블록 상태와 게임 규칙(스크립트)은 서버에만 있다. 클라이언트는 받은 상태를 그릴 뿐이다.</li>
 *   <li><b>캐릭터는 클라이언트 소유</b>: 로블록스처럼 자기 캐릭터의 이동·충돌은 각자 브라우저가 계산하고 위치만 보낸다.
 *       서버는 "너무 빨리 움직였는지"만 검사한다. 그래야 내 캐릭터가 입력 지연 없이 바로 움직인다.</li>
 *   <li><b>틱</b>: 초당 20번(50ms) 블록 이동(moveTo) → 타이머 실행 → 닿음 판정 → 바뀐 것만 모든 플레이어에게 전송.</li>
 * </ul>
 */
public class Room implements HostApi.Target {

    private static final Logger log = LoggerFactory.getLogger(Room.class);

    static final int TICK_MS = 50;
    /** 캐릭터 상자의 반 크기 (가로 2, 키 4, 깊이 2). 클라이언트 physics.js 의 PLAYER_HALF 와 같아야 한다 */
    static final double[] PLAYER_HALF = {1, 2, 1};
    /** 스크립트가 정할 수 있는 캐릭터 크기(배). runtime.js 의 MIN_SCALE, MAX_SCALE 과 같아야 한다 */
    static final double MIN_SCALE = 0.5;
    static final double MAX_SCALE = 3;
    /** 순간이동한 자리에서 이만큼 겹친 것은 끼인 것이 아니다. playerSize.ts 의 isStuck 과 같아야 한다 */
    private static final double STUCK_SLACK = 0.01;
    /** 위치 검사용 최대 속도. 가장 빠르게 걸으면서(50) 가장 빠르게 떨어질 때(80)의 94.4보다 커야 한다 */
    static final double MAX_SPEED = 95;
    /** 네트워크 지연으로 위치가 조금 늦게·몰려 오는 것을 받아 주는 여유 거리 */
    static final double MOVE_SLACK = 3;
    /** 이보다 낮으면 떨어진 것이다. runtime.js 의 VOID_Y 와 같아야 한다 */
    static final double VOID_Y = -80;
    static final int MAX_PARTS = 3000;
    static final int MAX_QUESTION_CHARS = 100;
    static final int MAX_CHOICE_CHARS = 30;
    /** runtime.js 의 MAX_ASK_CHOICES 와 같아야 한다 */
    static final int MAX_CHOICES = 6;
    /** 순위표 값(문자열)의 최대 글자 수. 바뀔 때마다 모두에게 보내므로 짧아야 한다 */
    static final int MAX_STAT_CHARS = 50;
    static final int MAX_SCREEN_TEXT_CHARS = 100;
    static final int MAX_SCREEN_TEXT_LINES = 5;
    static final int CHAT_MIN_INTERVAL_MS = 300;
    static final long RIDING_MS = 500;
    /** 클릭할 수 있는 거리(캐릭터 중심에서 블록 표면까지). 클라이언트 click.ts 의 MAX_CLICK_DISTANCE 와 같아야 한다 */
    static final double MAX_CLICK_DISTANCE = 32;
    /** 사람이 빠르게 연달아 눌러도 넉넉한 값. 매크로가 스크립트를 쉬지 않고 돌리지 못하게 한다 */
    static final int CLICK_MIN_INTERVAL_MS = 100;
    /** 한 사람이 같은 키를 다시 누를 수 있을 때까지. 클릭과 같은 이유로 막는다. 다른 키를 거의 함께 누른 것은 정상이라 키마다 따로 센다 */
    static final int KEY_MIN_INTERVAL_MS = 100;
    /** 구매 창을 닫은 뒤 다시 띄울 수 있을 때까지. 닿을 때마다 부르는 스크립트가 구매 창으로 화면을 도배하지 못하게 한다 */
    static final int PURCHASE_GAP_MS = 3000;
    /** 강제로 닫을 때 스크립트가 스스로 끝나기를 기다리는 시간 */
    static final int SHUTDOWN_GRACE_SECONDS = 3;
    /** ping 에 이만큼 연달아 답이 없으면 끊긴 사람으로 보고 내보낸다. 느린 사람은 처음 맵을 받는 동안 답이 늦을 수 있어 넉넉히 둔다 */
    static final int MAX_MISSED_PINGS = 3;

    final String key;
    private final String title;
    private final boolean draft;
    /** 수업용 비공개 방이면 true. 방 코드를 아는 사람만 들어오고(RoomManager 가 확인), 비어도 바로 닫지 않는다 */
    private final boolean privateRoom;
    /** 비공개 방이 아무도 없는 채로 이만큼(밀리초) 지나면 닫는다 */
    private final long emptyGraceMs;
    private final String dimension;
    private final boolean is2d;
    private final String skyColor;
    private final Object managerLock;
    private final Runnable onClosed;
    private final ObjectMapper mapper;
    /** 이 방이 쓰는 게임 저장소. RoomManager 가 방을 열 때 받아 오고, 방이 닫히면 RoomManager 가 돌려준다 */
    private final DataStore store;
    private final ScheduledExecutorService loop;
    private final HttpGateway.Grant grant;
    /** 상품 코드 → 이 게임에 등록된 상품. 방을 열 때 읽은 값이라, 그 뒤에 등록한 상품은 다음에 여는 방부터 보인다 */
    private final Map<String, Product> products;
    /** 공개 방에서 난 스크립트 오류를 받는 곳. 테스트 플레이 방에서는 쓰지 않는다 */
    private final Consumer<String> onPublicScriptError;
    /**
     * 플레이어 번호 → 회원 번호. 나간 뒤에도 지우지 않아야 onLeave 에서 단어장에 저장할 수 있다.
     * 들어올 때 입장권에 담긴 회원 번호로 채운다. 플레이는 로그인한 회원만 할 수 있어 게스트는 없다
     */
    private final Map<String, Long> memberIds = new HashMap<>();
    /**
     * 지금 방에 있는 회원 → 그 회원의 접속 수. 친구 목록의 "플레이 중인 게임"과 공개 목록의 플레이 인원에서 다른 스레드가 읽는다.
     * memberIds 와 달리 나가면 지운다. 같은 회원이 탭 두 개로 들어올 수 있어 수를 센다
     */
    private final Map<Long, Integer> presentMembers = new ConcurrentHashMap<>();

    private final Map<String, Part> parts = new LinkedHashMap<>();
    private final Map<String, PlayerState> players = new LinkedHashMap<>();
    private final Map<String, String> playerBySession = new HashMap<>();
    /** 스크립트가 클릭을 받는 블록. 화면이 커서를 바꾸고 클릭을 보낼 수 있게 알려 준다 */
    private final Set<String> clickableParts = new LinkedHashSet<>();
    private final Timers timers = new Timers();
    private final PartMoves moves = new PartMoves();
    private final TickChanges changes = new TickChanges();
    private final TouchDetector touches;
    private final ListenedKeys keys;
    private final ScriptLog scriptLog;
    private final ScriptRequests requests;
    private final RoomMessages messages;
    private final InputRest inputRest = new InputRest();
    private final String scriptCode;
    private final List<ScriptModule> scriptModules;
    /** 접속해 있는 연결. 방이 멈춰 있어도 밖에서 끊을 수 있게 loop 밖에서도 읽는다 */
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    private volatile ServerScript script; // shutdown 이 다른 스레드에서 읽는다
    private volatile boolean stoppedAtFirstJoin; // 방 배정이 다른 스레드에서 읽는다
    private boolean statsDirty;
    private int playerSeq;
    private int partSeq;
    /** 비공개 방이 빈 뒤 닫을 예약. loop 스레드에서만 읽고 쓴다 */
    private ScheduledFuture<?> emptyClose;

    /** RoomManager 의 락 안에서만 읽고 쓴다 */
    int pendingJoins;
    boolean closed;
    /** 이 방의 자리 수. 들어오는 중인 사람(pendingJoins)과 들어온 사람을 함께 센다. RoomManager 의 락 안에서만 읽고 쓴다 */
    int seats;

    /**
     * @param privateRoom  수업용 비공개 방이면 true. 처음엔 아무도 없으므로, emptyGraceMs 안에 아무도 들어오지 않으면 닫힌다
     * @param emptyGraceMs 비공개 방이 아무도 없는 채로 이만큼(밀리초) 지나면 닫는다. 비공개 방이 아니면 쓰지 않는다
     * @param pingIntervalMs 살아 있는지 묻는 ping 을 보내는 간격(밀리초)
     */
    Room(String key, String title, boolean draft, boolean privateRoom, long emptyGraceMs, long pingIntervalMs, Place place, Object managerLock,
         Runnable onClosed, ObjectMapper mapper, DataStore store, HttpGateway gateway, HttpGateway.Grant grant,
         PlayVocabularyService vocabularyService, List<Product> products, Consumer<String> onPublicScriptError) {
        this.key = key;
        this.title = title;
        this.draft = draft;
        this.privateRoom = privateRoom;
        this.emptyGraceMs = emptyGraceMs;
        this.dimension = place.dimension;
        this.is2d = "2d".equals(dimension);
        this.skyColor = place.skyColor;
        this.managerLock = managerLock;
        this.onClosed = onClosed;
        this.mapper = mapper;
        this.store = store;
        this.scriptCode = place.script;
        this.scriptModules = List.copyOf(place.modules);
        this.grant = grant;
        this.products = products.stream().collect(Collectors.toUnmodifiableMap(Product::getCode, product -> product));
        this.onPublicScriptError = onPublicScriptError;
        for (Part p : place.parts) parts.put(p.id, p.copy());
        this.loop = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "room-" + key);
            t.setDaemon(true);
            return t;
        });
        this.touches = new TouchDetector(parts, players, is2d, touchListener());
        this.keys = new ListenedKeys(mapper);
        this.scriptLog = new ScriptLog(mapper);
        this.requests = new ScriptRequests(loop, gateway, grant, vocabularyService, mapper, this::dispatch);
        this.messages = new RoomMessages(mapper);
        loop.execute(() -> script = new ServerScript(scriptCode, scriptModules, mapper.writeValueAsString(parts.values()), this));
        loop.scheduleAtFixedRate(this::safeTick, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
        // 정해진 시각마다(AtFixedRate) 돌리면, 서버가 멈췄다 깨어날 때 밀린 만큼 한꺼번에 돌아 멀쩡한 사람까지 내보낸다
        loop.scheduleWithFixedDelay(this::safeCheckAlive, pingIntervalMs, pingIntervalMs, TimeUnit.MILLISECONDS);
        // 비공개 방은 만든 사람이 코드를 나눠 주는 동안 비어 있다. 그동안 닫지 않고, 오래 아무도 오지 않을 때만 닫는다
        if (privateRoom) loop.execute(this::closeIfEmpty);
    }

    // ------------------------------------------------------------------ 입장 / 퇴장 / 메시지 (웹소켓 스레드 → loop)

    /** 그 회원이 지금 이 방에 있는지. 친구 목록의 "플레이 중인 게임"용 */
    boolean hasMember(long memberId) {
        return presentMembers.containsKey(memberId);
    }

    /** 지금 이 방에 있는 회원 번호. 탭 두 개로 들어온 회원도 하나다 */
    Set<Long> presentMemberIds() {
        return presentMembers.keySet();
    }

    long gameAppId() {
        return grant.gameId();
    }

    String title() {
        return title;
    }

    boolean isDraft() {
        return draft;
    }

    boolean isPrivate() {
        return privateRoom;
    }

    /** @param owned 들어오는 회원이 가진 이 게임 상품의 코드 */
    void enqueueJoin(WebSocketSession session, String name, long memberId, Set<String> owned) {
        sessions.put(session.getId(), session);
        loop.execute(() -> {
            synchronized (managerLock) {
                pendingJoins--;
            }
            join(session, name, memberId, owned);
        });
    }

    void enqueueLeave(String sessionId) {
        sessions.remove(sessionId);
        loop.execute(() -> leave(sessionId));
    }

    void enqueuePong(String sessionId) {
        try {
            loop.execute(() -> {
                PlayerState p = players.get(playerBySession.get(sessionId));
                if (p != null) p.missedPings = 0;
            });
        } catch (RejectedExecutionException e) {
            // 방이 닫힌 뒤 연결이 끊기기 전에 온 답. 버린다
        }
    }

    void enqueueMessage(String sessionId, String payload) {
        try {
            loop.execute(() -> onMessage(sessionId, payload));
        } catch (RejectedExecutionException e) {
            // 방이 닫힌 뒤 연결이 끊기기 전에 온 메시지. 버린다
        }
    }

    /** 회원이 이 게임의 상품을 샀다. 탭을 여러 개 열었으면 모두에 알린다. 이 방에 없는 회원이면 아무 일도 하지 않는다 */
    void enqueuePurchase(long memberId, String code) {
        try {
            loop.execute(() -> {
                for (PlayerState p : List.copyOf(players.values())) {
                    if (memberIds.get(p.id) != memberId) continue;
                    p.owned.add(code);
                    dispatch("purchase", mapper.createObjectNode().put("playerId", p.id).put("code", code));
                }
            });
        } catch (RejectedExecutionException ignored) {
            // 그 사이 방이 닫힘. 다시 들어오면 가진 것으로 나온다
        }
    }

    private void join(WebSocketSession raw, String name, long memberId, Set<String> owned) {
        if (!raw.isOpen()) {
            // 들어오기 전에 연결이 끊겼으면 잡아 둔 자리를 돌려준다
            synchronized (managerLock) {
                seats--;
            }
            closeIfEmpty();
            return;
        }
        // 비공개 방이 비어서 잡아 둔 닫기 예약을 푼다
        if (emptyClose != null) {
            emptyClose.cancel(false);
            emptyClose = null;
        }
        PlayerState p = new PlayerState();
        touches.join(p);
        p.id = "u" + (++playerSeq);
        p.name = name;
        p.color = String.format("#%06x", java.awt.Color.HSBtoRGB(ThreadLocalRandom.current().nextFloat(), 0.55f, 0.9f) & 0xffffff);
        p.outbox = new Outbox(raw);
        p.pos = spawnPosition(1);
        p.path.reset(p.pos);
        p.move.reset(now());
        players.put(p.id, p);
        playerBySession.put(raw.getId(), p.id);
        memberIds.put(p.id, memberId);
        presentMembers.merge(memberId, 1, Integer::sum);

        send(p, initMessage(p));
        scriptLog.takeEarly().forEach(log -> send(p, log));

        ObjectNode joined = mapper.createObjectNode();
        joined.put("t", "join");
        joined.set("player", messages.player(p));
        broadcastExcept(p.id, joined);

        statsDirty = true;
        p.owned.addAll(owned);
        // 회원 번호는 스크립트에만 준다. 다른 사람 화면으로 가는 메시지(RoomMessages.player)에는 넣지 않는다
        ObjectNode e = mapper.createObjectNode().put("id", p.id).put("memberId", memberId).put("name", p.name).put("color", p.color);
        owned.forEach(e.putArray("owned")::add);
        dispatch("join", e);
        if (playerSeq == 1 && isScriptStopped()) stoppedAtFirstJoin = true;
    }

    /** 방에 들어온 플레이어가 처음 받는, 지금 방의 모든 것 */
    private ObjectNode initMessage(PlayerState p) {
        ObjectNode init = mapper.createObjectNode();
        init.put("t", "init");
        init.put("you", p.id);
        init.put("n", p.seq);
        init.put("title", title);
        init.put("draft", draft);
        init.put("dimension", dimension);
        init.put("skyColor", skyColor);
        init.put("scriptStopped", isScriptStopped());
        ArrayNode partList = init.putArray("parts");
        for (Part part : parts.values()) partList.add(messages.part(part));
        clickableParts.forEach(init.putArray("clickable")::add);
        keys.writeAll(init, p);
        ArrayNode list = init.putArray("players");
        for (PlayerState other : players.values()) list.add(messages.player(other));
        return init;
    }

    private void leave(String sessionId) {
        String id = playerBySession.remove(sessionId);
        PlayerState p = id == null ? null : players.remove(id);
        if (p != null) {
            synchronized (managerLock) {
                seats--;
            }
            Long memberId = memberIds.get(p.id);
            if (memberId != null) presentMembers.computeIfPresent(memberId, (member, count) -> count == 1 ? null : count - 1);
            broadcast(mapper.createObjectNode().put("t", "leave").put("id", p.id));
            statsDirty = true;
            // leave 뒤에는 스크립트가 이 플레이어를 모르므로 먼저 알린다
            for (String partId : p.touching) dispatch("touchEnded", touchJson(p, partId));
            dispatch("leave", mapper.createObjectNode().put("id", p.id));
        }
        closeIfEmpty();
    }

    private void safeCheckAlive() {
        try {
            checkAlive();
        } catch (RuntimeException e) {
            log.warn("room {} 연결 확인 실패", key, e); // 예외가 나가면 다음 확인이 예약되지 않는다
        }
    }

    /**
     * 신호 없이 끊긴 사람(공유기가 꺼짐 등)을 내보낸다. 이런 연결은 close 이벤트가 몇 분 뒤에나 와서, 그동안 캐릭터가 방에 남고 자리도 차지한다.
     * 위치 메시지로는 알 수 없다. 브라우저 탭을 숨기면 연결은 살아 있어도 위치를 보내지 않는다.
     */
    private void checkAlive() {
        for (Map.Entry<String, String> entry : List.copyOf(playerBySession.entrySet())) {
            PlayerState p = players.get(entry.getValue());
            if (p == null) continue;
            if (p.missedPings >= MAX_MISSED_PINGS) {
                sessions.remove(entry.getKey());
                p.outbox.close();
                leave(entry.getKey());
                continue;
            }
            p.missedPings++;
            p.outbox.send(new PingMessage());
        }
    }

    private void onMessage(String sessionId, String payload) {
        PlayerState p = players.get(playerBySession.get(sessionId));
        if (p == null) return;
        p.missedPings = 0;
        JsonNode m;
        try {
            m = mapper.readTree(payload);
        } catch (RuntimeException e) {
            return;
        }
        switch (m.path("t").asString("")) {
            case "pos" -> onPosition(p, m);
            case "chat" -> onChat(p, m.path("text").asString(""));
            case "click" -> onClick(p, m.path("id").asString(""));
            case "key" -> onKey(p, m.path("key").asString(""));
            case "answer" -> onAnswer(p, m.path("id").asInt(0), m.path("choice").asInt(-1));
            case "purchaseClosed" -> onPurchaseClosed(p);
            default -> {
            }
        }
    }

    /** 채팅: 모두에게 보여주고, 스크립트의 players.onChat 에도 알린다 (끝말잇기는 이걸로 단어를 받는다) */
    private void onChat(PlayerState p, String raw) {
        String text = raw.replaceAll("[\\p{Cntrl}\\p{Cs}]", " ").strip();
        if (text.isEmpty()) return;
        text = clip(text, 100);
        if (now() < p.nextChatAt) return; // 도배 방지
        ObjectNode msg = mapper.createObjectNode();
        msg.put("t", "chat");
        msg.put("id", p.id);
        msg.put("name", p.name);
        msg.put("text", text);
        broadcast(msg);
        dispatch("chat", mapper.createObjectNode().put("playerId", p.id).put("text", text));
        // 클릭처럼 스크립트가 끝난 때부터 센다
        p.nextChatAt = now() + CHAT_MIN_INTERVAL_MS;
    }

    /**
     * 클라이언트가 보낸 내 캐릭터 위치. 텔레포트(리스폰) 이전 번호(n)로 온 위치는 버린다.
     * 너무 멀리 움직였으면(순간이동 핵 등) 받아들이지 않고 직전 위치로 되돌린다.
     */
    private void onPosition(PlayerState p, JsonNode m) {
        if (m.path("n").asInt(-1) != p.seq) return;
        JsonNode arr = m.path("p");
        if (!arr.isArray() || arr.size() != 3) return;
        double[] np = {arr.get(0).asDouble(Double.NaN), arr.get(1).asDouble(Double.NaN), arr.get(2).asDouble(Double.NaN)};
        for (double v : np) if (!Double.isFinite(v)) return;
        if (is2d) np[2] = 0;

        double bodyScale = p.acceptBodyScale(m.path("s").asDouble(Double.NaN));
        // 크기가 바뀌면 발은 그대로 있고 중심만 오르내린다. 그만큼은 움직인 거리로 세지 않는다
        double lift = PLAYER_HALF[1] * (bodyScale - p.bodyScale);
        double dist = Math.sqrt(sq(np[0] - p.pos[0]) + sq(np[1] - p.pos[1] - lift) + sq(np[2] - p.pos[2]));
        // 메시지 간격이 아니라 실제 흐른 시간만큼만 움직일 수 있다. 위치를 아주 자주 보내도 더 빨리 가지 못한다
        if (!p.move.tryMove(dist, now())) {
            teleport(p, p.pos);
            return;
        }
        if (bodyScale != p.bodyScale) {
            p.bodyScale = bodyScale;
            p.path.shiftY(lift);
            changes.playerResized(p.id);
        }
        p.pos = np;
        p.path.add(np);
        p.yaw = m.path("r").asDouble(0);
        p.riding = PlayerState.Riding.read(m.path("on"));
        p.ridingUntil = now() + RIDING_MS;
    }

    /**
     * 플레이어가 블록을 클릭했다. 무엇을 눌렀는지는 화면이 정하므로, 클릭을 받는 블록인지와 거리를 여기서도 확인한다.
     * 앞에 다른 블록이 가렸는지는 화면만 확인한다. 카메라 위치를 서버가 모르기 때문이다.
     */
    private void onClick(PlayerState p, String partId) {
        if (!clickableParts.contains(partId)) return;
        // 화면은 지금 위치로, 서버는 마지막으로 받은 위치로 재므로 조금 더 멀어도 받는다
        if (distance(p.pos, parts.get(partId)) > MAX_CLICK_DISTANCE + MOVE_SLACK) return;
        long start = now();
        if (start < p.nextClickAt || inputRest.isResting(start)) return;
        dispatch("click", mapper.createObjectNode().put("playerId", p.id).put("partId", partId));
        // 스크립트가 끝난 때부터 센다. 시작할 때부터 세면 느린 스크립트가 도는 동안 밀린 클릭이 쉬지 않고 이어서 실행된다
        long end = now();
        p.nextClickAt = end + CLICK_MIN_INTERVAL_MS;
        inputRest.add(start, end);
    }

    /** 플레이어가 키를 눌렀다. 화면은 스크립트가 받는 키만 보내지만, 고친 화면도 있으므로 여기서도 확인한다 */
    private void onKey(PlayerState p, String key) {
        if (!keys.contains(key)) return;
        long start = now();
        if (start < p.nextKeyAt.getOrDefault(key, Long.MIN_VALUE) || inputRest.isResting(start)) return;
        dispatch("key", mapper.createObjectNode().put("playerId", p.id).put("key", key));
        // 클릭처럼 스크립트가 끝난 때부터 센다
        long end = now();
        p.nextKeyAt.put(key, end + KEY_MIN_INTERVAL_MS);
        inputRest.add(start, end);
    }

    /** 플레이어가 질문의 버튼을 눌렀다. 클릭과 달리 한 번만 오므로 버리지 않고, 다음 틱에 스크립트를 부른다 */
    private void onAnswer(PlayerState p, int askId, int choice) {
        if (p.question == null || p.question.id() != askId || choice < 0 || choice >= p.question.choiceCount()) return;
        if (p.answer == null) p.answer = choice;
    }

    /** 받아 둔 답을 스크립트에 알린다. 클릭·키처럼 스크립트가 돈 시간만큼 쉬고, 쉬는 동안의 답은 다음 틱으로 미룬다 */
    private void deliverAnswers() {
        for (PlayerState p : players.values()) {
            if (p.answer == null) continue;
            long start = now();
            if (inputRest.isResting(start)) return;
            ObjectNode e = mapper.createObjectNode().put("playerId", p.id).put("id", p.question.id()).put("choice", p.answer);
            p.question = null;
            p.answer = null;
            dispatch("answer", e);
            inputRest.add(start, now());
        }
    }

    /** 플레이어가 구매 확인 창을 닫았다. 사고 닫은 것인지는 묻지 않는다. 산 것은 구매 API 쪽에서만 알려 준다 */
    private void onPurchaseClosed(PlayerState p) {
        if (!p.purchaseOpen) return;
        p.purchaseOpen = false;
        p.nextPurchaseAt = now() + PURCHASE_GAP_MS;
    }

    // ------------------------------------------------------------------ 틱

    private void safeTick() {
        try {
            tick();
        } catch (RuntimeException e) {
            log.warn("room {} tick 실패", key, e);
        }
    }

    private void tick() {
        if (players.isEmpty()) return;
        advanceMoves(); // 타이머와 닿음 판정이 이번 틱의 자리를 보게 먼저 옮긴다
        deliverAnswers(); // 제한 시간이 끝나는 틱에 누른 답도 받게 타이머보다 먼저
        timers.runDue(now(), id -> dispatch("timer", mapper.createObjectNode().put("id", id)));

        for (PlayerState p : new ArrayList<>(players.values())) {
            if (p.pos[1] < VOID_Y) respawn(p); // 맵 밖으로 떨어지면 리스폰
        }
        touches.detect();
        notifyRespawns();

        broadcast(tickMessage());
        for (PlayerState p : players.values()) sendOwnChanges(p);
        keys.labelsChecked();
        if (statsDirty) {
            statsDirty = false;
            broadcast(messages.stats(players.values()));
        }
    }

    /** 모두에게 보내는 이번 틱의 상태 */
    private ObjectNode tickMessage() {
        ObjectNode msg = mapper.createObjectNode();
        msg.put("t", "tick");
        ArrayNode ps = msg.putArray("players");
        for (PlayerState p : players.values()) messages.writePosition(ps.addObject(), p, p.isRiding(parts, now()));
        changes.writeTo(msg, parts, players, messages);
        keys.writeNew(msg);
        return msg;
    }

    /** 그 플레이어의 화면에만 알릴 것. 한 틱에 여러 번 바뀌어도 마지막 값만 보낸다 */
    private void sendOwnChanges(PlayerState p) {
        sendKeyLabels(p);
        if (p.newMovement != null) {
            send(p, p.newMovement);
            p.newMovement = null;
        }
        if (p.newLaunch != 0) {
            send(p, mapper.createObjectNode().put("t", "launch").put("power", p.newLaunch));
            p.newLaunch = 0;
        }
        if (p.takeNewScale()) send(p, mapper.createObjectNode().put("t", "scale").put("scale", p.scale));
        if (p.newQuestion != null) {
            send(p, p.newQuestion);
            p.newQuestion = null;
        }
        if (!p.screenText.equals(p.sentScreenText)) {
            send(p, mapper.createObjectNode().put("t", "screenText").put("text", p.screenText));
            p.sentScreenText = p.screenText;
        }
    }

    /** 키 설명은 사람마다 다를 수 있어, 보이는 설명이 바뀐 사람에게만 따로 보낸다. 모두에게 가는 tick 에 담으면 바뀐 블록까지 사람마다 다시 만들게 된다. */
    private void sendKeyLabels(PlayerState p) {
        ArrayNode labels = keys.takeChangedLabels(p);
        if (labels == null) return;
        ObjectNode msg = mapper.createObjectNode().put("t", "tick");
        msg.putArray("players");
        msg.set("keyLabels", labels);
        send(p, msg);
    }

    private void advanceMoves() {
        List<String> arrived = moves.advance(now(), (id, at) -> {
            Part part = parts.get(id);
            if (Arrays.equals(part.position, at)) return;
            touches.recordMove(part);
            part.position = at;
            changes.partChanged(id);
        });
        if (arrived.isEmpty()) return;
        // 한 번에 알린다. 하나씩 알리면 먼저 도착한 블록의 다음 코드가, 같이 도착한 다른 블록의 이동을 끊은 것으로 만들 수 있다
        ObjectNode e = mapper.createObjectNode();
        arrived.forEach(e.putArray("ids")::add);
        dispatch("moved", e);
    }

    /** 되살아난 플레이어를 틱마다 한 번 알린다. 핸들러가 다시 respawn 을 불러도 다음 틱에 알리므로 끝없이 되풀이되어 방이 멈추지 않는다 */
    private void notifyRespawns() {
        List<PlayerState> respawned = players.values().stream().filter(p -> p.respawned).toList();
        respawned.forEach(p -> p.respawned = false);
        for (PlayerState p : respawned) dispatch("respawn", mapper.createObjectNode().put("playerId", p.id));
    }

    private TouchDetector.Listener touchListener() {
        return new TouchDetector.Listener() {
            @Override
            public void onTouch(PlayerState p, String partId, String side) {
                dispatch("touch", touchJson(p, partId).put("side", side));
            }

            @Override
            public void onTouchEnded(PlayerState p, String partId) {
                dispatch("touchEnded", touchJson(p, partId));
            }
        };
    }

    private ObjectNode touchJson(PlayerState p, String partId) {
        return mapper.createObjectNode().put("playerId", p.id).put("partId", partId);
    }

    // ------------------------------------------------------------------ 스크립트가 부르는 기능 (HostApi.Target)

    @Override
    public void setPart(String id, String key, String valueJson) {
        Part p = parts.get(id);
        if (p == null) return;
        JsonNode v = mapper.readTree(valueJson);
        switch (key) {
            case "name" -> p.name = v.asString(p.name);
            case "shape" -> p.shape = v.asString(p.shape);
            case "position" -> {
                touches.recordMove(p);
                p.position = vec(v, p.position);
                moves.stop(id);
            }
            case "size" -> p.size = vec(v, p.size);
            case "color" -> p.color = v.asString(p.color);
            case "transparency" -> p.transparency = v.asDouble(p.transparency);
            case "layer" -> p.layer = v.asInt(p.layer);
            case "canCollide" -> p.canCollide = v.asBoolean(p.canCollide);
            case "text" -> p.text = v.asString(p.text);
            default -> {
                return;
            }
        }
        p.normalize();
        if (is2d) p.position[2] = 0;
        changes.partChanged(id);
    }

    @Override
    public String createPart(String partJson) {
        if (parts.size() >= MAX_PARTS) throw new IllegalStateException("블록은 " + MAX_PARTS + "개까지 만들 수 있습니다");
        Part p = mapper.readValue(partJson, Part.class);
        p.id = "s" + (++partSeq);
        p.kind = Part.KIND_PART;
        p.normalize();
        if (is2d) p.position[2] = 0;
        parts.put(p.id, p);
        changes.partChanged(p.id);
        return mapper.writeValueAsString(p);
    }

    @Override
    public void destroyPart(String id) {
        if (parts.remove(id) == null) return;
        moves.stop(id);
        clickableParts.remove(id);
        changes.partRemoved(id);
        for (PlayerState p : players.values()) p.touching.remove(id);
    }

    /**
     * 움직이는 블록 수는 따로 막지 않는다. every 로 모든 블록을 직접 옮길 때와 보내는 메시지가 같고, 틱마다 스크립트를 부르지 않아 서버는 덜 바쁘다.
     */
    @Override
    public void movePart(String id, String positionJson, double seconds) {
        Part p = parts.get(id);
        if (p == null) return;
        Part goal = p.copy();
        goal.position = vec(mapper.readTree(positionJson), p.position);
        goal.normalize();
        if (is2d) goal.position[2] = 0;
        moves.start(id, p.position, goal.position, seconds, now());
    }

    @Override
    public String partPosition(String id) {
        Part p = parts.get(id);
        return p == null ? "null" : mapper.writeValueAsString(p.position);
    }

    @Override
    public void setClickable(String id) {
        if (parts.containsKey(id) && clickableParts.add(id)) changes.partClickable(id);
    }

    @Override
    public void listenKey(String key) {
        keys.listen(key);
    }

    @Override
    public void setKeyLabel(String key, String label) {
        keys.setLabel(key, label);
    }

    @Override
    public void setPlayerKeyLabel(String playerId, String key, String label) {
        PlayerState p = players.get(playerId);
        if (p != null) keys.setPlayerLabel(p, key, label);
    }

    @Override
    public String playerPosition(String playerId) {
        PlayerState p = players.get(playerId);
        return p == null ? "null" : mapper.writeValueAsString(p.pos);
    }

    @Override
    public void respawn(String playerId) {
        PlayerState p = players.get(playerId);
        if (p != null) respawn(p);
    }

    private void respawn(PlayerState p) {
        p.newLaunch = 0; // 순간이동은 속도를 버리므로, 그 전에 튕긴 것도 버린다
        // 커진 크기에 맞춰 높이 놓으면 천장이 낮은 시작 지점에서 지붕 위로 올라간다. 처음 크기로 놓으면 화면이 자리를 보고 다시 키운다
        teleport(p, p.respawnPosition != null ? p.respawnPosition : spawnPosition(Math.min(1, p.bodyScale)));
        p.respawned = true;
    }

    @Override
    public void setPlayerColor(String playerId, String color) {
        PlayerState p = players.get(playerId);
        // 스크립트가 내장 함수를 바꿔 runtime.js 의 검사를 피해도 색이 아닌 값을 보내지 않는다
        if (p == null || !color.matches("#[0-9a-fA-F]{6}") || color.equals(p.color)) return;
        p.color = color;
        changes.playerRecolored(playerId);
    }

    /** 화면에는 소수 둘째 자리까지만 보낸다. 서서히 바꿔도 눈에 보일 만큼 달라졌을 때만 알리게 된다 */
    @Override
    public void setPlayerTransparency(String playerId, double transparency) {
        PlayerState p = players.get(playerId);
        // runtime.js 의 검사와 상관없이 0~1 이 아닌 값(NaN 포함)은 보내지 않는다
        if (p == null || !(transparency >= 0 && transparency <= 1)) return;
        double rounded = Math.round(transparency * 100) / 100.0;
        if (rounded == p.transparency) return;
        p.transparency = rounded;
        changes.playerFaded(playerId);
    }

    /** 여기서는 정하기만 한다. 다음 틱에 그 플레이어의 화면에 알리고, 화면이 실제로 커진 뒤에 다른 사람에게 알린다 */
    @Override
    public void setPlayerScale(String playerId, double scale) {
        PlayerState p = players.get(playerId);
        // runtime.js 의 검사와 상관없이 범위를 벗어난 값(NaN 포함)은 보내지 않는다
        if (p != null && scale >= MIN_SCALE && scale <= MAX_SCALE) p.scale = Math.round(scale * 100) / 100.0;
    }

    /** @param positionJson null 이면 시작 지점으로 되돌린다 */
    @Override
    public void setRespawnPosition(String playerId, String positionJson) {
        PlayerState p = players.get(playerId);
        if (p == null) return;
        p.respawnPosition = positionJson == null ? null : vec(mapper.readTree(positionJson), null);
        if (p.respawnPosition != null && is2d) p.respawnPosition[2] = 0;
    }

    /** 한 번에 여러 번 물어도 메시지는 하나만 가게, 다음 틱에 마지막 질문만 보낸다 */
    @Override
    public int ask(String playerId, int askId, String question, String choicesJson) {
        PlayerState p = players.get(playerId);
        if (p == null) return -1;
        int previousAnswer = p.takeAnswer();
        ObjectNode shown = mapper.createObjectNode().put("id", askId).put("text", clip(question, MAX_QUESTION_CHARS));
        ArrayNode choices = shown.putArray("choices");
        for (JsonNode choice : mapper.readTree(choicesJson)) {
            if (choices.size() < MAX_CHOICES) choices.add(clip(choice.asString(""), MAX_CHOICE_CHARS));
        }
        p.question = new PlayerState.Question(askId, choices.size());
        p.newQuestion = mapper.createObjectNode().put("t", "question");
        p.newQuestion.set("question", shown);
        return previousAnswer;
    }

    @Override
    public int closeQuestion(String playerId) {
        PlayerState p = players.get(playerId);
        if (p == null || p.question == null) return -1;
        int answer = p.takeAnswer();
        p.question = null;
        p.newQuestion = mapper.createObjectNode().put("t", "question");
        p.newQuestion.putNull("question");
        return answer;
    }

    /** 한 번에 여러 번 바꿔도 메시지는 하나만 가게, 다음 틱에 마지막 값을 보낸다 */
    @Override
    public void setMovement(String playerId, double walkSpeed, double jumpPower, boolean variableJump) {
        PlayerState p = players.get(playerId);
        if (p != null) p.newMovement = mapper.createObjectNode().put("t", "movement").put("walkSpeed", walkSpeed).put("jumpPower", jumpPower).put("variableJump", variableJump);
    }

    /** 한 번에 여러 번 튕겨도 메시지는 하나만 가게, 다음 틱에 마지막 값을 보낸다. 순간이동은 바로 보내므로 순간이동한 뒤에 튕기면 화면도 그 순서로 받는다 */
    @Override
    public void launchPlayer(String playerId, double power) {
        PlayerState p = players.get(playerId);
        if (p != null) p.newLaunch = power;
    }

    /** 매 틱 바꿔도 메시지는 하나만 가게, 다음 틱에 마지막 값이 보낸 값과 다를 때만 보낸다 */
    @Override
    public String setScreenText(String playerId, String text) {
        String shown = Arrays.stream(clip(text, MAX_SCREEN_TEXT_CHARS).split("\n", -1))
                .limit(MAX_SCREEN_TEXT_LINES).collect(Collectors.joining("\n"));
        PlayerState p = players.get(playerId);
        if (p != null) p.screenText = shown;
        return shown;
    }

    @Override
    public void message(String playerId, String text) {
        PlayerState p = players.get(playerId);
        if (p != null) send(p, mapper.createObjectNode().put("t", "msg").put("text", clip(text, 200)));
    }

    @Override
    public void broadcast(String text) {
        broadcast(mapper.createObjectNode().put("t", "msg").put("text", clip(text, 200)));
    }

    @Override
    public void setStat(String playerId, String key, String valueJson) {
        PlayerState p = players.get(playerId);
        if (p == null) return;
        if (!p.stats.containsKey(key) && p.stats.size() >= 5) throw new IllegalStateException("stat 은 5개까지입니다");
        JsonNode value = mapper.readTree(valueJson);
        if (value.isString()) value = mapper.getNodeFactory().stringNode(clip(value.asString(), MAX_STAT_CHARS));
        p.stats.put(clip(key, 20), value);
        statsDirty = true;
    }

    @Override
    public void setTimer(int timerId, double delayMs, boolean repeat) {
        timers.set(timerId, delayMs, repeat, now());
    }

    @Override
    public void clearTimer(int timerId) {
        timers.clear(timerId);
    }

    @Override
    public String storeGet(String key) {
        return store.get(key); // 메모리에서만 읽는다. 방 루프를 DB 때문에 멈추지 않게
    }

    @Override
    public String storeSet(String key, String valueJson) {
        return store.set(key, valueJson); // DB 저장은 DataStore 가 다른 스레드에서 한다
    }

    @Override
    public void storeRemove(String key) {
        store.remove(key);
    }

    /**
     * 스크립트의 print / 오류. 만드는 사람이 보는 것이라 테스트 플레이 방에만 보낸다. 공개 방에 보내면 다른 플레이어가 브라우저에서 볼 수 있다.
     * 공개 방의 오류는 따로 모아 게임 주인에게만 보여 준다.
     */
    @Override
    public void log(String level, String text) {
        if (!draft) {
            if ("error".equals(level)) onPublicScriptError.accept(text);
            return;
        }
        if (players.isEmpty()) {
            scriptLog.keep(level, text);
            return;
        }
        ObjectNode msg = scriptLog.limit(level, text, now());
        if (msg != null) broadcast(msg);
    }

    @Override
    public void teleportPlayer(String playerId, String positionJson) {
        PlayerState p = players.get(playerId);
        if (p == null) return;
        double[] pos = vec(mapper.readTree(positionJson), null);
        if (pos == null) return;
        for (double v : pos) if (!Double.isFinite(v)) return;
        if (is2d) pos[2] = 0;
        p.newLaunch = 0; // 순간이동은 속도를 버리므로, 그 전에 튕긴 것도 버린다
        teleport(p, pos);
    }

    @Override
    public boolean hasSecret(String name) {
        return grant.secrets().containsKey(name);
    }

    @Override
    public String fetch(int requestId, String url, String optionsJson) {
        return requests.fetch(requestId, url, optionsJson);
    }

    @Override
    public String saveToVocabulary(int requestId, String playerId, String word) {
        return requests.saveToVocabulary(requestId, memberIds.get(playerId), word);
    }

    @Override
    public String checkNoun(int requestId, String word) {
        return requests.checkNoun(requestId, word);
    }

    @Override
    public String randomNoun(int requestId, String firstChar, int maxLength) {
        return requests.randomNoun(requestId, firstChar, maxLength);
    }

    @Override
    public boolean hasProduct(String code) {
        return products.containsKey(code);
    }

    /** 돌려주는 이유는 스크립트가 플레이어에게 그대로 보여 주는 문구다. */
    @Override
    public String promptPurchase(String playerId, String code) {
        PlayerState p = players.get(playerId);
        Product product = products.get(code);
        if (p == null || product == null) return "구매할 수 없습니다";
        if (p.owned.contains(code)) return "이미 가진 상품입니다";
        if (p.purchaseOpen) return "구매 창이 이미 열려 있습니다";
        if (now() < p.nextPurchaseAt) return "잠시 뒤에 다시 시도해 주세요";
        p.purchaseOpen = true;
        // 구매 API는 그때 로그인한 계정으로 산다. 화면이 플레이 중인 회원과 같은지 확인할 수 있게 회원 번호도 보낸다
        send(p, mapper.createObjectNode().put("t", "purchase").put("buyerId", memberIds.get(playerId))
                .put("productId", product.getId()).put("name", product.getName()).put("price", product.getPrice()));
        return null;
    }

    // ------------------------------------------------------------------ 도우미

    /** 스크립트가 완전히 멈춰 게임이 더 진행되지 않는지. 아무 스레드에서나 불러도 된다 */
    boolean isScriptStopped() {
        ServerScript s = script;
        return s != null && s.isDead();
    }

    /** 시작하다가, 또는 첫 사람의 입장을 처리하다가 멈췄는지. 이런 게임은 방을 새로 열어도 바로 멈춘다 */
    boolean isStoppedAtFirstJoin() {
        return stoppedAtFirstJoin;
    }

    private void dispatch(String type, ObjectNode payload) {
        if (script == null || isScriptStopped()) return;
        script.dispatch(type, payload.toString());
        // 이유는 만든 사람만 본다(log). 플레이하는 사람에게는 멈춘 것만 알린다
        if (isScriptStopped()) broadcast(mapper.createObjectNode().put("t", "scriptStopped"));
    }

    /** 서버가 캐릭터 위치를 정할 때(리스폰, 되돌리기). 번호(seq)를 올려 그 전 위치 보고는 무시하게 한다 */
    private void teleport(PlayerState p, double[] pos) {
        p.seq++;
        p.pos = pos.clone();
        // 화면(myMovement.ts 의 teleport)과 같은 규칙. 커진 몸이 바닥에 묻힌 채로 재면 바닥 아래의 블록에도 닿는다
        if (p.bodyScale > 1 && parts.values().stream().anyMatch(part -> part.canCollide && overlaps(p.pos, p.half(), part, -STUCK_SLACK))) {
            p.bodyScale = 1;
            changes.playerResized(p.id);
        }
        p.riding = null;
        p.path.reset(p.pos);
        p.move.reset(now());
        send(p, messages.teleport(p));
    }

    private double[] spawnPosition(double scale) {
        List<Part> spawns = parts.values().stream().filter(p -> Part.KIND_SPAWN.equals(p.kind)).toList();
        if (spawns.isEmpty()) return new double[] {0, 10, 0};
        Part s = spawns.get(ThreadLocalRandom.current().nextInt(spawns.size()));
        return new double[] {s.position[0], s.position[1] + s.size[1] / 2 + PLAYER_HALF[1] * scale + 0.05, is2d ? 0 : s.position[2]};
    }

    private void send(PlayerState p, ObjectNode msg) {
        p.outbox.send(RoomMessages.toText(msg));
    }

    private void broadcast(ObjectNode msg) {
        broadcastExcept(null, msg);
    }

    private void broadcastExcept(String exceptId, ObjectNode msg) {
        TextMessage text = RoomMessages.toText(msg); // 사람마다 다시 만들지 않고 하나를 함께 쓴다
        for (PlayerState p : players.values()) if (!p.id.equals(exceptId)) p.outbox.send(text);
    }

    /**
     * 방이 비었으면 닫는다. loop 스레드에서만 부른다.
     * <p>
     * 비공개 방은 바로 닫지 않고 emptyGraceMs 뒤에 다시 본다. 수업 중 잠깐 모두 나갔다가(쉬는 시간, 새로고침) 같은 코드로 다시 들어올 수 있게 한다.
     * 그사이 누가 들어왔다 나가면 예약을 새로 잡으므로, 마지막 사람이 나간 때부터 emptyGraceMs 동안 비어 있어야 닫힌다.
     */
    private void closeIfEmpty() {
        if (!privateRoom) {
            closeNowIfEmpty();
            return;
        }
        synchronized (managerLock) {
            if (!players.isEmpty() || pendingJoins > 0 || closed) return;
        }
        if (emptyClose != null) emptyClose.cancel(false);
        emptyClose = loop.schedule(this::closeNowIfEmpty, emptyGraceMs, TimeUnit.MILLISECONDS);
    }

    private void closeNowIfEmpty() {
        synchronized (managerLock) {
            if (!players.isEmpty() || pendingJoins > 0 || closed) return;
            closed = true;
        }
        dispose();
    }

    /**
     * 사람이 있어도 방을 닫는다. RoomManager 가 closed 를 true 로 바꾼 뒤에 부른다.
     * 스크립트가 loop 를 붙잡고 있을 수 있으므로, 연결은 loop 를 기다리지 않고 바로 끊는다.
     */
    void shutdown(CloseStatus reason) {
        loop.execute(() -> {
            try {
                for (String sessionId : List.copyOf(playerBySession.keySet())) leave(sessionId); // 스크립트가 onLeave 에서 저장할 기회를 준다
            } finally {
                dispose(); // 예외가 나도 저장소와 스레드를 돌려준다
            }
        });
        for (WebSocketSession session : sessions.values()) {
            // 받는 쪽이 느리면 오래 걸릴 수 있어서 하나씩 따로 끊는다
            Thread.startVirtualThread(() -> {
                try {
                    session.close(reason);
                } catch (IOException | RuntimeException e) {
                    log.debug("연결을 끊지 못했습니다: room={}", key, e);
                }
            });
        }
        Thread.ofPlatform().daemon().name("room-shutdown-" + key).start(() -> {
            try {
                if (loop.awaitTermination(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) return;
                log.warn("방을 닫는데 {}초 안에 끝나지 않아 스크립트를 멈춥니다. 나가면서 저장할 값이 빠질 수 있습니다: room={}",
                        SHUTDOWN_GRACE_SECONDS, key);
                // 스크립트가 붙잡고 있으면 밖에서 멈춘다. 멈출 수 없는 계산이면 close 도 끝나지 않으므로 따로 부른다
                ServerScript s = script;
                if (s != null) Thread.ofPlatform().daemon().name("script-stop").start(s::close);
                if (!loop.awaitTermination(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
                    log.error("방을 닫았지만 스크립트가 멈추지 않습니다. 서버를 다시 시작해야 합니다: room={}", key);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void dispose() {
        // 남은 닫기 예약을 지운다. 지우지 않으면 loop 가 예약 시각까지 끝나지 않는다
        if (emptyClose != null) emptyClose.cancel(false);
        onClosed.run();
        if (script != null) script.close();
        loop.shutdown();
    }

    /** 앞에서부터 max자만 남긴다. 이모지처럼 두 칸을 쓰는 글자가 끝에 걸리면 반쪽만 남기지 않고 뺀다 */
    static String clip(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max);
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
