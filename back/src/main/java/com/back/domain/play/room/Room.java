package com.back.domain.play.room;

import com.back.domain.play.datastore.DataStore;
import com.back.domain.play.game.place.Part;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.place.ScriptModule;
import com.back.domain.play.http.HttpGateway;
import com.back.domain.play.script.HostApi;
import com.back.domain.play.script.ServerScript;
import java.io.IOException;
import com.back.domain.play.vocabulary.PlayVocabularyService;
import com.back.domain.shop.product.entity.Product;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;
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
    /** 캐릭터 상자의 반 크기 (가로 2, 키 4, 깊이 2). 클라이언트 engine.js 의 PLAYER_HALF 와 같아야 한다 */
    static final double[] PLAYER_HALF = {1, 2, 1};
    /** 스크립트가 정할 수 있는 캐릭터 크기(배). runtime.js 의 MIN_SCALE, MAX_SCALE 과 같아야 한다 */
    static final double MIN_SCALE = 0.5;
    static final double MAX_SCALE = 3;
    /** 순간이동한 자리에서 이만큼 겹친 것은 끼인 것이 아니다. playerSize.ts 의 isStuck 과 같아야 한다 */
    private static final double STUCK_SLACK = 0.01;
    /** 화면에 보낸 크기를 몇 개까지 기억할지. 크기를 틱마다 바꿔도 5초 늦은 답까지 알아본다 */
    private static final int MAX_SENT_SCALES = 100;
    /** 위치 검사용 최대 속도. 가장 빠르게 걸으면서(50) 가장 빠르게 떨어질 때(80)의 94.4보다 커야 한다 */
    static final double MAX_SPEED = 95;
    /** 네트워크 지연으로 위치가 조금 늦게·몰려 오는 것을 받아 주는 여유 거리 */
    static final double MOVE_SLACK = 3;
    /** 이보다 낮으면 떨어진 것이다. runtime.js 의 VOID_Y 와 같아야 한다 */
    static final double VOID_Y = -80;
    /** 이만큼 떨어져 있어도 닿은 것으로 본다. 벽에 막힌 캐릭터는 벽과 겹치지 않기 때문이다 */
    static final double TOUCH_MARGIN = 0.15;
    /** 블록을 한 번에 이보다 멀리 옮기면 순간이동으로 본다. 화면도 이때는 부드럽게 옮기지 않는다. partMotion.ts 의 MAX_SLIDE_DISTANCE 와 같아야 한다 */
    private static final double MAX_PART_STEP = 8;
    static final int MAX_PARTS = 3000;
    static final int MAX_QUESTION_CHARS = 100;
    static final int MAX_CHOICE_CHARS = 30;
    /** runtime.js 의 MAX_ASK_CHOICES 와 같아야 한다 */
    static final int MAX_CHOICES = 6;
    /** 순위표 값(문자열)의 최대 글자 수. 바뀔 때마다 모두에게 보내므로 짧아야 한다 */
    static final int MAX_STAT_CHARS = 50;
    static final int MAX_SCREEN_TEXT_CHARS = 100;
    static final int MAX_SCREEN_TEXT_LINES = 5;
    static final int MAX_KEY_LABEL_CHARS = 20;
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    static final int MAX_LOGS_PER_SEC = 20;
    static final int MAX_EARLY_LOGS = 50;
    /** print 가 위의 한도를 다 채워도 오류는 보이게, 오류만 더 쓸 수 있는 자리 */
    static final int EXTRA_ERROR_LOGS = 10;
    static final int MAX_PENDING_FETCHES = 10;
    /** 방에 있는 모두가 한꺼번에 저장해도 넉넉한 값. 스크립트가 반복문으로 불러도 요청이 끝없이 쌓이지 않게 한다 */
    static final int MAX_PENDING_SAVES = 20;
    /** 단어장 저장과 같은 이유로 막는다. 사전 확인과 단어 고르기(korean.isNoun, randomNoun)를 합쳐 센다. 끝말잇기처럼 한 번에 한 단어씩 묻는 게임에는 넉넉하다 */
    static final int MAX_PENDING_NOUN_CHECKS = 20;
    static final int CHAT_MIN_INTERVAL_MS = 300;
    /** 타고 있는 발판의 자리가 화면과 서버에서 이보다 다르면 탄 것으로 보지 않는다 */
    static final double MAX_RIDING_GAP = 8;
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
    /** 짝이 없는 서로게이트. 짝이 맞는 이모지는 한 글자로 읽혀 걸리지 않는다 */
    private static final Pattern LONE_SURROGATE = Pattern.compile("\\p{Cs}");

    final String key;
    private final String title;
    private final boolean draft;
    /** 수업용 비공개 방이면 true. 방 코드를 아는 사람만 들어오고(RoomManager 가 확인), 비어도 바로 닫지 않는다 */
    private final boolean privateRoom;
    /** 비공개 방이 아무도 없는 채로 이만큼(밀리초) 지나면 닫는다 */
    private final long emptyGraceMs;
    private final String dimension;
    private final String skyColor;
    private final Object managerLock;
    private final Runnable onClosed;
    private final ObjectMapper mapper;
    /** 이 방이 쓰는 게임 저장소. RoomManager 가 방을 열 때 받아 오고, 방이 닫히면 RoomManager 가 돌려준다 */
    private final DataStore store;
    private final ScheduledExecutorService loop;
    private final HttpGateway gateway;
    private final HttpGateway.Grant grant;
    private final PlayVocabularyService vocabularyService;
    /** 상품 코드 → 이 게임에 등록된 상품. 방을 열 때 읽은 값이라, 그 뒤에 등록한 상품은 다음에 여는 방부터 보인다 */
    private final Map<String, Product> products;
    /** 공개 방에서 난 스크립트 오류를 받는 곳. 테스트 플레이 방에서는 쓰지 않는다 */
    private final Consumer<String> onPublicScriptError;
    private int pendingFetches;
    private int pendingSaves;
    private int pendingNounChecks;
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
    private final Map<Integer, Timer> timers = new HashMap<>();
    /** moveTo 로 움직이고 있는 블록 id → 그 이동 */
    private final Map<String, Move> moves = new LinkedHashMap<>();
    /**
     * 옮겨진 블록 id → (그때의 touchTurn → 옮기기 전 자리). 블록이 어느 쪽에서 다가와 닿았는지 볼 때 쓴다.
     * 한 사람의 핸들러가 옮긴 블록을 뒤의 사람은 같은 틱에 이미 옮겨진 자리로 판정하므로, 사람마다 마지막 판정 뒤의 이동만 골라 본다.
     */
    private final Map<String, TreeMap<Integer, double[]>> movedFrom = new HashMap<>();
    /** 지금까지 한 사람씩 닿음을 판정한 횟수 */
    private int touchTurn;
    private final Set<String> dirtyParts = new LinkedHashSet<>();
    private final Set<String> removedParts = new LinkedHashSet<>();
    /** 스크립트가 클릭을 받는 블록. 화면이 커서를 바꾸고 클릭을 보낼 수 있게 알려 준다 */
    private final Set<String> clickableParts = new LinkedHashSet<>();
    /** 그중 아직 화면에 알리지 않은 것 */
    private final Set<String> newClickableParts = new LinkedHashSet<>();
    /** 스크립트가 받는 키(대문자나 숫자). 화면은 이 키만 보낸다 */
    private final Set<String> listenedKeys = new LinkedHashSet<>();
    /** 그중 아직 화면에 알리지 않은 것 */
    private final Set<String> newListenedKeys = new LinkedHashSet<>();
    /** 받는 키마다 화면에 보여 줄 설명. 설명이 없는 키는 들어 있지 않다 */
    private final Map<String, String> keyLabels = new HashMap<>();
    private boolean keyLabelsDirty;
    private final InputRest inputRest = new InputRest();
    /** 색이 바뀌었는데 아직 화면에 알리지 않은 플레이어 */
    private final Set<String> recoloredPlayers = new LinkedHashSet<>();
    /** 투명도가 바뀌었는데 아직 화면에 알리지 않은 플레이어 */
    private final Set<String> fadedPlayers = new LinkedHashSet<>();
    /** 화면에서 크기가 바뀌어 다음 틱에 모두에게 알릴 플레이어 */
    private final Set<String> resizedPlayers = new LinkedHashSet<>();
    private final String scriptCode;
    private final List<ScriptModule> scriptModules;
    /** 접속해 있는 연결. 방이 멈춰 있어도 밖에서 끊을 수 있게 loop 밖에서도 읽는다 */
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    private volatile ServerScript script; // shutdown 이 다른 스레드에서 읽는다
    private boolean statsDirty;
    private int playerSeq;
    private int partSeq;
    private long logWindowStart;
    private int logsInWindow;
    /** 테스트 플레이 방에서, 첫 사람이 들어오기 전에 스크립트가 남긴 로그. 스크립트가 먼저 실행되므로, 모아 두지 않으면 시작할 때 난 오류를 만드는 사람이 못 본다 */
    private final List<ObjectNode> earlyLogs = new ArrayList<>();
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
        this.skyColor = place.skyColor;
        this.managerLock = managerLock;
        this.onClosed = onClosed;
        this.mapper = mapper;
        this.store = store;
        this.scriptCode = place.script;
        this.scriptModules = List.copyOf(place.modules);
        this.gateway = gateway;
        this.grant = grant;
        this.vocabularyService = vocabularyService;
        this.products = products.stream().collect(Collectors.toUnmodifiableMap(Product::getCode, product -> product));
        this.onPublicScriptError = onPublicScriptError;
        for (Part p : place.parts) parts.put(p.id, p.copy());
        this.loop = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "room-" + key);
            t.setDaemon(true);
            return t;
        });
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
        p.touchTurn = touchTurn;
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

        ObjectNode init = mapper.createObjectNode();
        init.put("t", "init");
        init.put("you", p.id);
        init.put("n", p.seq);
        init.put("title", title);
        init.put("draft", draft);
        init.put("dimension", dimension);
        init.put("skyColor", skyColor);
        ArrayNode partList = init.putArray("parts");
        for (Part part : parts.values()) partList.add(partJson(part));
        clickableParts.forEach(init.putArray("clickable")::add);
        listenedKeys.forEach(init.putArray("keys")::add);
        p.sentKeyLabels = keyLabelsFor(p);
        init.set("keyLabels", p.sentKeyLabels);
        ArrayNode list = init.putArray("players");
        for (PlayerState other : players.values()) list.add(playerJson(other));
        send(p, init);
        earlyLogs.forEach(log -> send(p, log));
        earlyLogs.clear();

        ObjectNode joined = mapper.createObjectNode();
        joined.put("t", "join");
        joined.set("player", playerJson(p));
        broadcastExcept(p.id, joined);

        statsDirty = true;
        p.owned.addAll(owned);
        // 회원 번호는 스크립트에만 준다. 다른 사람 화면으로 가는 playerJson 에는 넣지 않는다
        ObjectNode e = mapper.createObjectNode().put("id", p.id).put("memberId", memberId).put("name", p.name).put("color", p.color);
        owned.forEach(e.putArray("owned")::add);
        dispatch("join", e);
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
            for (String partId : p.touching) dispatchTouch("touchEnded", p, partId, null);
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
        if ("2d".equals(dimension)) np[2] = 0;

        double bodyScale = readBodyScale(p, m);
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
            resizedPlayers.add(p.id);
        }
        p.pos = np;
        p.path.add(np);
        p.yaw = m.path("r").asDouble(0);
        p.riding = readRiding(m.path("on"));
        p.ridingUntil = now() + RIDING_MS;
    }

    /**
     * 화면이 지금 쓰는 캐릭터 크기. 스크립트가 크기를 바꿔도 자리가 좁으면 화면은 바로 커지지 않으므로, 위치와 함께 받는다.
     * 화면에 보낸 크기와, 자리가 없을 때 돌아가는 처음 크기(1)만 받는다. 다른 값이면 지금 크기를 그대로 쓴다.
     * 크기를 서서히 바꾸면 답이 오기 전에 다음 크기로 바뀌므로, 마지막 것만이 아니라 보낸 것을 모두 기억해 견준다.
     */
    private static double readBodyScale(PlayerState p, JsonNode m) {
        double scale = m.path("s").asDouble(Double.NaN);
        int sent = p.sentScales.indexOf(scale);
        if (sent >= 0) p.sentScales.subList(0, sent).clear(); // 화면은 그보다 전의 크기로 돌아가지 않는다
        return sent >= 0 || scale == 1 ? scale : p.bodyScale;
    }

    private static Riding readRiding(JsonNode on) {
        double[] offset = vec(on.path("o"), null);
        if (offset == null) return null;
        for (double v : offset) if (!Double.isFinite(v)) return null;
        return new Riding(on.path("id").asString(""), offset);
    }

    /**
     * 화면이 보낸 발판과 그 위의 자리를 다른 사람에게 알려도 되는지. 화면의 발판은 서버보다 조금 늦으므로 그만큼의 차이는 받는다.
     * 많이 다르면 발판이 순간이동했거나 거짓 값이다. 보내면 다른 사람 화면에서 캐릭터가 엉뚱한 곳에 보인다.
     */
    private boolean isRiding(PlayerState p) {
        if (p.riding == null || now() > p.ridingUntil) return false;
        Part part = parts.get(p.riding.partId);
        if (part == null) return false;
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += sq(part.position[i] + p.riding.offset[i] - p.pos[i]);
        return sum <= sq(MAX_RIDING_GAP);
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
        if (!listenedKeys.contains(key)) return;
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
        if (p.question == null || p.question.id != askId || choice < 0 || choice >= p.question.choiceCount) return;
        if (p.answer == null) p.answer = choice;
    }

    /** 받아 둔 답을 스크립트에 알린다. 클릭·키처럼 스크립트가 돈 시간만큼 쉬고, 쉬는 동안의 답은 다음 틱으로 미룬다 */
    private void deliverAnswers() {
        for (PlayerState p : players.values()) {
            if (p.answer == null) continue;
            long start = now();
            if (inputRest.isResting(start)) return;
            ObjectNode e = mapper.createObjectNode().put("playerId", p.id).put("id", p.question.id).put("choice", p.answer);
            p.question = null;
            p.answer = null;
            dispatch("answer", e);
            inputRest.add(start, now());
        }
    }

    /** 점에서 블록 표면까지의 거리. 블록 안이면 0 */
    private static double distance(double[] pos, Part part) {
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += sq(Math.max(0, Math.abs(pos[i] - part.position[i]) - part.size[i] / 2));
        return Math.sqrt(sum);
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
        runDueTimers();

        for (PlayerState p : new ArrayList<>(players.values())) {
            if (p.pos[1] < VOID_Y) respawn(p); // 맵 밖으로 떨어지면 리스폰
        }
        detectTouches();
        notifyRespawns();

        ObjectNode msg = mapper.createObjectNode();
        msg.put("t", "tick");
        ArrayNode ps = msg.putArray("players");
        for (PlayerState p : players.values()) {
            ObjectNode o = ps.addObject();
            o.put("id", p.id);
            ArrayNode pos = o.putArray("p");
            for (double v : p.pos) pos.add(Math.round(v * 100) / 100.0);
            o.put("r", Math.round(p.yaw * 100) / 100.0);
            if (isRiding(p)) {
                ObjectNode on = o.putObject("on").put("id", p.riding.partId);
                ArrayNode offset = on.putArray("o");
                for (double v : p.riding.offset) offset.add(Math.round(v * 100) / 100.0);
            }
        }
        if (!recoloredPlayers.isEmpty()) {
            ArrayNode colors = msg.putArray("colors");
            for (String id : recoloredPlayers) {
                PlayerState p = players.get(id);
                if (p != null) colors.addObject().put("id", id).put("color", p.color);
            }
            recoloredPlayers.clear();
        }
        if (!fadedPlayers.isEmpty()) {
            ArrayNode transparencies = msg.putArray("transparencies");
            for (String id : fadedPlayers) {
                PlayerState p = players.get(id);
                if (p != null) transparencies.addObject().put("id", id).put("transparency", p.transparency);
            }
            fadedPlayers.clear();
        }
        if (!resizedPlayers.isEmpty()) {
            ArrayNode scales = msg.putArray("scales");
            for (String id : resizedPlayers) {
                PlayerState p = players.get(id);
                if (p != null) scales.addObject().put("id", id).put("scale", p.bodyScale);
            }
            resizedPlayers.clear();
        }
        if (!dirtyParts.isEmpty()) {
            ArrayNode changed = msg.putArray("parts");
            for (String id : dirtyParts) {
                Part part = parts.get(id);
                if (part != null) changed.add(partJson(part));
            }
            dirtyParts.clear();
        }
        if (!removedParts.isEmpty()) {
            ArrayNode removed = msg.putArray("removed");
            removedParts.forEach(removed::add);
            removedParts.clear();
        }
        if (!newClickableParts.isEmpty()) {
            newClickableParts.forEach(msg.putArray("clickable")::add);
            newClickableParts.clear();
        }
        if (!newListenedKeys.isEmpty()) {
            newListenedKeys.forEach(msg.putArray("keys")::add);
            newListenedKeys.clear();
        }
        broadcast(msg);

        for (PlayerState p : players.values()) {
            if (keyLabelsDirty || p.keyLabelsDirty) sendKeyLabels(p);
            if (p.newMovement != null) {
                send(p, p.newMovement);
                p.newMovement = null;
            }
            if (p.newLaunch != 0) {
                send(p, mapper.createObjectNode().put("t", "launch").put("power", p.newLaunch));
                p.newLaunch = 0;
            }
            if (p.scale != p.sentScales.getLast()) {
                if (p.sentScales.size() == MAX_SENT_SCALES) p.sentScales.removeFirst();
                p.sentScales.add(p.scale);
                send(p, mapper.createObjectNode().put("t", "scale").put("scale", p.scale));
            }
            if (p.newQuestion != null) {
                send(p, p.newQuestion);
                p.newQuestion = null;
            }
            if (!p.screenText.equals(p.sentScreenText)) {
                send(p, mapper.createObjectNode().put("t", "screenText").put("text", p.screenText));
                p.sentScreenText = p.screenText;
            }
        }
        keyLabelsDirty = false;
        if (statsDirty) {
            statsDirty = false;
            ObjectNode stats = mapper.createObjectNode();
            stats.put("t", "stats");
            ArrayNode rows = stats.putArray("rows");
            for (PlayerState p : players.values()) {
                ObjectNode row = rows.addObject();
                row.put("id", p.id);
                row.put("name", p.name);
                row.set("stats", mapper.valueToTree(p.stats));
            }
            broadcast(stats);
        }
    }

    /**
     * 키 설명은 사람마다 다를 수 있어, 보이는 설명이 바뀐 사람에게만 따로 보낸다. 모두에게 가는 tick 에 담으면 바뀐 블록까지 사람마다 다시 만들게 된다.
     * 스크립트가 매 틱 다시 정해도 마지막으로 보낸 것과 같으면 보내지 않는다.
     */
    private void sendKeyLabels(PlayerState p) {
        p.keyLabelsDirty = false;
        ArrayNode labels = keyLabelsFor(p);
        if (labels.equals(p.sentKeyLabels)) return;
        p.sentKeyLabels = labels;
        ObjectNode msg = mapper.createObjectNode().put("t", "tick");
        msg.putArray("players");
        msg.set("keyLabels", labels);
        send(p, msg);
    }

    /**
     * moveTo 로 움직이는 블록을 지금 있어야 할 자리로 옮긴다. 틱마다 조금씩 더하지 않고 흐른 시간으로 계산하므로, 틱이 밀려도 늦게 도착하지 않는다.
     * 방이 비어 틱이 쉬는 동안에도 타이머처럼 시간은 흐른 것으로 본다.
     */
    private void advanceMoves() {
        if (moves.isEmpty()) return;
        long t = now();
        ObjectNode e = mapper.createObjectNode();
        ArrayNode arrived = e.putArray("ids");
        for (Iterator<Map.Entry<String, Move>> it = moves.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Move> entry = it.next();
            Part part = parts.get(entry.getKey());
            double[] at = entry.getValue().positionAt(t);
            if (!Arrays.equals(part.position, at)) {
                recordMove(part);
                part.position = at;
                dirtyParts.add(part.id);
            }
            if (entry.getValue().isDone(t)) {
                it.remove();
                arrived.add(part.id);
            }
        }
        // 한 번에 알린다. 하나씩 알리면 먼저 도착한 블록의 다음 코드가, 같이 도착한 다른 블록의 이동을 끊은 것으로 만들 수 있다
        if (!arrived.isEmpty()) dispatch("moved", e);
    }

    private void runDueTimers() {
        long t = now();
        List<Map.Entry<Integer, Timer>> due = new ArrayList<>();
        for (Map.Entry<Integer, Timer> e : timers.entrySet()) if (e.getValue().dueAt <= t) due.add(e);
        due.sort((a, b) -> Long.compare(a.getValue().dueAt, b.getValue().dueAt));
        for (Map.Entry<Integer, Timer> e : due) {
            Timer timer = e.getValue();
            if (timers.get(e.getKey()) != timer) continue; // 앞선 타이머가 취소함
            if (timer.periodMs > 0) {
                timer.dueAt += timer.periodMs;
                if (timer.dueAt <= t) timer.dueAt = t + timer.periodMs; // 밀렸으면 따라잡지 않고 건너뜀
            } else {
                timers.remove(e.getKey());
            }
            dispatch("timer", mapper.createObjectNode().put("id", e.getKey()));
        }
    }

    /** 캐릭터 상자와 블록 상자가 겹치기 시작한 순간에 touch, 떨어진 순간에 touchEnded 이벤트를 보낸다 (로블록스 Touched, TouchEnded 와 같음). */
    private void detectTouches() {
        int firstTurn = touchTurn;
        for (PlayerState p : new ArrayList<>(players.values())) {
            // 지난 틱부터 지나온 블록을 처음 닿은 순서로, 그다음에 움직이지 않았는데 닿은 블록(블록이 다가온 경우)
            Map<String, Double> touchedAt = new LinkedHashMap<>();
            Map<String, String> sides = new HashMap<>(); // 새로 닿은 블록만
            double[] half = p.half();
            for (Part part : parts.values()) {
                double at = p.path.firstTouch(part, half, TOUCH_MARGIN);
                if (at < Double.POSITIVE_INFINITY || overlaps(p.pos, half, part, TOUCH_MARGIN)) {
                    touchedAt.put(part.id, at);
                }
            }
            List<Part> solids = touchedAt.keySet().stream().map(parts::get).filter(part -> part.canCollide).toList();
            for (String partId : touchedAt.keySet()) {
                if (p.touching.contains(partId)) continue;
                Part part = parts.get(partId);
                sides.put(partId, p.path.touchedSide(part, partFrom(part, p.touchTurn), half, TOUCH_MARGIN, "2d".equals(dimension), solids));
            }
            p.touchTurn = ++touchTurn;
            p.path.reset(p.pos); // 아래에서 스크립트가 순간이동시킬 수 있으므로 먼저 비운다

            Set<String> notified = new LinkedHashSet<>(p.touching);
            int seq = p.seq;
            for (String partId : touchedAt.keySet().stream().sorted(Comparator.comparing(touchedAt::get)).toList()) {
                // 앞의 블록이 순간이동시켰으면 그 뒤의 길은 가지 않은 것이다
                if (p.seq != seq || !players.containsKey(p.id)) break;
                if (notified.add(partId)) dispatchTouch("touch", p, partId, sides.get(partId));
            }
            // 이미 알린 블록과 계속 닿아 있으면 다시 알리지 않는다. 밟은 블록 위로 순간이동시켜도 끝없이 되풀이되지 않게, 옮겨 간 자리에서 본다
            List<String> ended = notified.stream().filter(id -> !parts.containsKey(id) || !overlaps(p.pos, half, parts.get(id), TOUCH_MARGIN)).toList();
            ended.forEach(notified::remove);
            p.touching = notified;
            for (String partId : ended) dispatchTouch("touchEnded", p, partId, null);
        }
        // 이번 판정 전에 옮긴 것은 모두가 보았다
        movedFrom.values().removeIf(moves -> {
            moves.headMap(firstTurn, true).clear();
            return moves.isEmpty();
        });
    }

    /** 블록을 옮기기 직전에 부른다 */
    private void recordMove(Part part) {
        movedFrom.computeIfAbsent(part.id, id -> new TreeMap<>()).putIfAbsent(touchTurn, part.position);
    }

    /** 되살아난 플레이어를 틱마다 한 번 알린다. 핸들러가 다시 respawn 을 불러도 다음 틱에 알리므로 끝없이 되풀이되어 방이 멈추지 않는다 */
    private void notifyRespawns() {
        List<PlayerState> respawned = players.values().stream().filter(p -> p.respawned).toList();
        respawned.forEach(p -> p.respawned = false);
        for (PlayerState p : respawned) dispatch("respawn", mapper.createObjectNode().put("playerId", p.id));
    }

    /** 이 사람을 마지막으로 판정한 때(turn) 블록이 있던 자리. 순간이동했으면 다가온 쪽이 없으므로 지금 자리 */
    private double[] partFrom(Part part, int turn) {
        TreeMap<Integer, double[]> moves = movedFrom.get(part.id);
        Map.Entry<Integer, double[]> first = moves == null ? null : moves.ceilingEntry(turn);
        if (first == null) return part.position;
        double[] from = first.getValue();
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += sq(part.position[i] - from[i]);
        return sum > sq(MAX_PART_STEP) ? part.position : from;
    }

    /** side 는 닿은 블록의 면. touchEnded 에는 없다(null) */
    private void dispatchTouch(String type, PlayerState p, String partId, String side) {
        ObjectNode payload = mapper.createObjectNode().put("playerId", p.id).put("partId", partId);
        if (side != null) payload.put("side", side);
        dispatch(type, payload);
    }

    /** 플레이 화면에 보낼 블록. 에디터에서만 쓰는 값은 뺀다 */
    private ObjectNode partJson(Part part) {
        ObjectNode json = mapper.valueToTree(part);
        json.remove("locked");
        return json;
    }

    private static boolean overlaps(double[] center, double[] half, Part part, double margin) {
        for (int i = 0; i < 3; i++) {
            if (Math.abs(center[i] - part.position[i]) >= half[i] + part.size[i] / 2 + margin) return false;
        }
        return true;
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
                recordMove(p);
                p.position = vec(v, p.position);
                moves.remove(id);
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
        if ("2d".equals(dimension)) p.position[2] = 0;
        dirtyParts.add(id);
    }

    @Override
    public String createPart(String partJson) {
        if (parts.size() >= MAX_PARTS) throw new IllegalStateException("블록은 " + MAX_PARTS + "개까지 만들 수 있습니다");
        Part p = mapper.readValue(partJson, Part.class);
        p.id = "s" + (++partSeq);
        p.kind = Part.KIND_PART;
        p.normalize();
        if ("2d".equals(dimension)) p.position[2] = 0;
        parts.put(p.id, p);
        dirtyParts.add(p.id);
        return mapper.writeValueAsString(p);
    }

    @Override
    public void destroyPart(String id) {
        if (parts.remove(id) == null) return;
        moves.remove(id);
        dirtyParts.remove(id);
        removedParts.add(id);
        clickableParts.remove(id);
        newClickableParts.remove(id);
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
        if ("2d".equals(dimension)) goal.position[2] = 0;
        moves.put(id, new Move(p.position, goal.position, now(), seconds * 1000));
    }

    @Override
    public String partPosition(String id) {
        Part p = parts.get(id);
        return p == null ? "null" : mapper.writeValueAsString(p.position);
    }

    @Override
    public void setClickable(String id) {
        if (parts.containsKey(id) && clickableParts.add(id)) newClickableParts.add(id);
    }

    @Override
    public void listenKey(String key) {
        // 스크립트가 내장 함수를 바꿔 runtime.js 의 검사를 피해도, 화면에 보내는 목록이 끝없이 늘지 않게 한다
        if (!key.matches("[A-Z0-9]")) return;
        if (listenedKeys.add(key)) newListenedKeys.add(key);
    }

    @Override
    public void setKeyLabel(String key, String label) {
        if (!listenedKeys.contains(key)) return;
        String shown = cleanKeyLabel(label);
        String before = shown.isEmpty() ? keyLabels.remove(key) : keyLabels.put(key, shown);
        if (!shown.equals(before == null ? "" : before)) keyLabelsDirty = true;
    }

    @Override
    public void setPlayerKeyLabel(String playerId, String key, String label) {
        PlayerState p = players.get(playerId);
        if (p == null || !listenedKeys.contains(key)) return;
        if (label == null) p.keyLabels.remove(key);
        else p.keyLabels.put(key, cleanKeyLabel(label));
        p.keyLabelsDirty = true;
    }

    private static String cleanKeyLabel(String label) {
        // 아주 긴 글자를 통째로 다듬느라 방이 멈추지 않게 먼저 한 번 자른다
        String line = SPACES.matcher(clip(label, 1000)).replaceAll(" ").strip();
        return clip(line, MAX_KEY_LABEL_CHARS).strip();
    }

    /**
     * 이 플레이어에게 보일 설명을 키를 등록한 순서대로 모두 담는다. 따로 정한 설명이 있으면 모두의 설명 대신 쓴다.
     * {"E": "문 열기"} 모양이면 화면(JS)에서 숫자 키가 앞으로 와 순서가 바뀌므로 배열로 보낸다
     */
    private ArrayNode keyLabelsFor(PlayerState p) {
        ArrayNode list = mapper.createArrayNode();
        for (String key : listenedKeys) {
            String label = p.keyLabels.getOrDefault(key, keyLabels.getOrDefault(key, ""));
            if (!label.isEmpty()) list.addObject().put("key", key).put("label", label);
        }
        return list;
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
        recoloredPlayers.add(playerId);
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
        fadedPlayers.add(playerId);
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
        if (p.respawnPosition != null && "2d".equals(dimension)) p.respawnPosition[2] = 0;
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
        p.question = new Question(askId, choices.size());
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
        long d = (long) Math.max(0, Math.min(delayMs, 3_600_000));
        timers.put(timerId, new Timer(now() + d, repeat ? Math.max(d, TICK_MS) : 0));
    }

    @Override
    public void clearTimer(int timerId) {
        timers.remove(timerId);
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
        int extra = "error".equals(level) ? EXTRA_ERROR_LOGS : 0;
        if (players.isEmpty()) {
            // 시작 스크립트는 1초 안에 끝나므로 초당 제한을 걸지 않고 전체 개수만 제한한다
            if (earlyLogs.size() < MAX_EARLY_LOGS + extra) earlyLogs.add(logJson(level, text));
            return;
        }
        long t = now();
        if (t - logWindowStart > 1000) {
            logWindowStart = t;
            logsInWindow = 0;
        }
        if (logsInWindow >= MAX_LOGS_PER_SEC + extra) return;
        logsInWindow++;
        broadcast(logJson(level, text));
    }

    private ObjectNode logJson(String level, String text) {
        return mapper.createObjectNode().put("t", "log").put("level", level).put("text", clip(text, 500));
    }

    @Override
    public void teleportPlayer(String playerId, String positionJson) {
        PlayerState p = players.get(playerId);
        if (p == null) return;
        double[] pos = vec(mapper.readTree(positionJson), null);
        if (pos == null) return;
        for (double v : pos) if (!Double.isFinite(v)) return;
        if ("2d".equals(dimension)) pos[2] = 0;
        p.newLaunch = 0; // 순간이동은 속도를 버리므로, 그 전에 튕긴 것도 버린다
        teleport(p, pos);
    }

    @Override
    public boolean hasSecret(String name) {
        return grant.secrets().containsKey(name);
    }

    /**
     * 외부 요청은 다른 스레드(가상 스레드)에서 기다리고, 끝나면 결과를 방 루프에 작업으로 넣는다.
     * 그래서 응답이 5초 걸려도 게임(틱)은 멈추지 않고, 스크립트는 여전히 방 스레드에서만 실행된다.
     */
    @Override
    public String fetch(int requestId, String url, String optionsJson) {
        if (pendingFetches >= MAX_PENDING_FETCHES) return "동시에 보낼 수 있는 외부 요청 수(" + MAX_PENDING_FETCHES + ")를 넘었습니다";
        pendingFetches++;
        gateway.fetch(grant, url, optionsJson, result -> {
            try {
                loop.execute(() -> {
                    pendingFetches--;
                    ObjectNode e = mapper.createObjectNode();
                    e.put("id", requestId);
                    if (result.error() != null) e.put("error", result.error());
                    else e.put("response", result.responseJson());
                    dispatch("fetch", e);
                });
            } catch (RejectedExecutionException ignored) {
                // 그 사이 방이 닫힘
            }
        });
        return null;
    }

    /** 사전 조회와 DB 저장은 다른 스레드에서 하고, 결과만 방 루프에 넣는다. (fetch 와 같은 방식) */
    @Override
    public String saveToVocabulary(int requestId, String playerId, String word) {
        if (pendingSaves >= MAX_PENDING_SAVES) return "동시에 저장할 수 있는 단어 수(" + MAX_PENDING_SAVES + ")를 넘었습니다";
        pendingSaves++;
        vocabularyService.save(grant.gameId(), memberIds.get(playerId), word, error -> {
            try {
                loop.execute(() -> {
                    pendingSaves--;
                    ObjectNode e = mapper.createObjectNode().put("id", requestId);
                    if (error != null) e.put("error", error);
                    dispatch("vocabulary", e);
                });
            } catch (RejectedExecutionException ignored) {
                // 그 사이 방이 닫힘
            }
        });
        return null;
    }

    /** 사전 확인은 다른 스레드에서 하고, 결과만 방 루프에 넣는다. (saveToVocabulary 와 같은 방식) */
    @Override
    public String checkNoun(int requestId, String word) {
        if (pendingNounChecks >= MAX_PENDING_NOUN_CHECKS)
            return "동시에 확인할 수 있는 단어 수(" + MAX_PENDING_NOUN_CHECKS + ")를 넘었습니다";
        pendingNounChecks++;
        vocabularyService.checkNoun(grant.gameId(), word, result -> {
            try {
                loop.execute(() -> {
                    pendingNounChecks--;
                    ObjectNode e = mapper.createObjectNode().put("id", requestId);
                    if (result.error() != null) e.put("error", result.error());
                    else e.put("noun", result.noun());
                    dispatch("noun", e);
                });
            } catch (RejectedExecutionException ignored) {
                // 그 사이 방이 닫힘
            }
        });
        return null;
    }

    /** 단어 고르기도 사전 확인처럼 다른 스레드에서 하고, 결과만 방 루프에 넣는다. 기다리는 수는 사전 확인과 합쳐 센다 */
    @Override
    public String randomNoun(int requestId, String firstChar, int maxLength) {
        if (firstChar.length() != 1) return "첫 글자는 한 글자여야 합니다";
        if (pendingNounChecks >= MAX_PENDING_NOUN_CHECKS)
            return "동시에 확인할 수 있는 단어 수(" + MAX_PENDING_NOUN_CHECKS + ")를 넘었습니다";
        pendingNounChecks++;
        vocabularyService.randomNoun(grant.gameId(), firstChar.charAt(0), maxLength, result -> {
            try {
                loop.execute(() -> {
                    pendingNounChecks--;
                    ObjectNode e = mapper.createObjectNode().put("id", requestId);
                    if (result.error() != null) e.put("error", result.error());
                    else if (result.word() != null) e.put("word", result.word());
                    dispatch("randomNoun", e);
                });
            } catch (RejectedExecutionException ignored) {
                // 그 사이 방이 닫힘
            }
        });
        return null;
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

    private void dispatch(String type, ObjectNode payload) {
        if (script != null) script.dispatch(type, payload.toString());
    }

    /** 서버가 캐릭터 위치를 정할 때(리스폰, 되돌리기). 번호(seq)를 올려 그 전 위치 보고는 무시하게 한다 */
    private void teleport(PlayerState p, double[] pos) {
        p.seq++;
        p.pos = pos.clone();
        // 화면(playSession.ts)과 같은 규칙. 커진 몸이 바닥에 묻힌 채로 재면 바닥 아래의 블록에도 닿는다
        if (p.bodyScale > 1 && parts.values().stream().anyMatch(part -> part.canCollide && overlaps(p.pos, p.half(), part, -STUCK_SLACK))) {
            p.bodyScale = 1;
            resizedPlayers.add(p.id);
        }
        p.riding = null;
        p.path.reset(p.pos);
        p.move.reset(now());
        ObjectNode m = mapper.createObjectNode();
        m.put("t", "teleport");
        m.put("n", p.seq);
        ArrayNode arr = m.putArray("p");
        for (double v : pos) arr.add(v);
        send(p, m);
    }

    private double[] spawnPosition(double scale) {
        List<Part> spawns = parts.values().stream().filter(p -> Part.KIND_SPAWN.equals(p.kind)).toList();
        if (spawns.isEmpty()) return new double[] {0, 10, 0};
        Part s = spawns.get(ThreadLocalRandom.current().nextInt(spawns.size()));
        return new double[] {s.position[0], s.position[1] + s.size[1] / 2 + PLAYER_HALF[1] * scale + 0.05, "2d".equals(dimension) ? 0 : s.position[2]};
    }

    private ObjectNode playerJson(PlayerState p) {
        ObjectNode o = mapper.createObjectNode();
        o.put("id", p.id);
        o.put("name", p.name);
        o.put("color", p.color);
        o.put("transparency", p.transparency);
        o.put("scale", p.bodyScale);
        ArrayNode pos = o.putArray("p");
        for (double v : p.pos) pos.add(v);
        return o;
    }

    private void send(PlayerState p, ObjectNode msg) {
        p.outbox.send(toText(msg));
    }

    private void broadcast(ObjectNode msg) {
        broadcastExcept(null, msg);
    }

    private void broadcastExcept(String exceptId, ObjectNode msg) {
        TextMessage text = toText(msg); // 사람마다 다시 만들지 않고 하나를 함께 쓴다
        for (PlayerState p : players.values()) if (!p.id.equals(exceptId)) p.outbox.send(text);
    }

    /** 반쪽짜리 이모지 글자가 있으면 전송이 실패해 받는 사람이 모두 끊기므로 다른 글자로 바꾼다. */
    private static TextMessage toText(ObjectNode msg) {
        return new TextMessage(LONE_SURROGATE.matcher(msg.toString()).replaceAll("\uFFFD"));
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

    /** 답을 기다리는 질문 */
    private record Question(int id, int choiceCount) {}

    /** 타고 있는 발판과, 발판의 중심에서 본 캐릭터의 자리 */
    private record Riding(String partId, double[] offset) {}

    /** moveTo 한 번. 같은 빠르기로 곧게 간다 */
    private record Move(double[] from, double[] to, long startedAt, double durationMs) {
        boolean isDone(long t) {
            return t - startedAt >= durationMs;
        }

        double[] positionAt(long t) {
            if (isDone(t)) return to.clone(); // 계산 오차 없이 정확히 그 자리에 놓는다
            double ratio = (t - startedAt) / durationMs;
            double[] at = new double[3];
            for (int i = 0; i < 3; i++) at[i] = from[i] + (to[i] - from[i]) * ratio;
            return at;
        }
    }

    private static double[] vec(JsonNode v, double[] fallback) {
        if (!v.isArray() || v.size() != 3) return fallback;
        return new double[] {v.get(0).asDouble(), v.get(1).asDouble(), v.get(2).asDouble()};
    }

    /** 앞에서부터 max자만 남긴다. 이모지처럼 두 칸을 쓰는 글자가 끝에 걸리면 반쪽만 남기지 않고 뺀다 */
    static String clip(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max);
    }

    private static double sq(double x) {
        return x * x;
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    static final class PlayerState {
        String id;
        String name;
        String color;
        /** 화면에 보낸(보낼) 투명도. 0 이면 보이고 1 이면 안 보인다 */
        double transparency;
        /** 스크립트가 정한 크기(배) */
        double scale = 1;
        /** 화면에 보낸 크기를 보낸 순서대로. 화면이 답한 것보다 오래된 것은 지운다. 마지막 것은 늘 남는다 */
        final List<Double> sentScales = new ArrayList<>(List.of(1.0));
        /** 화면이 지금 쓰는 크기. 닿음 판정과 다른 사람 화면은 이 크기를 쓴다 */
        double bodyScale = 1;
        Outbox outbox;
        double[] pos;
        final MovePath path = new MovePath();
        /** 이 사람의 닿음을 마지막으로 판정한 때의 Room.touchTurn */
        int touchTurn;
        double yaw;
        /** 텔레포트 번호. 클라이언트가 보낸 위치의 n 과 다르면 옛 위치라서 버린다 */
        int seq;
        /** 이동 검사. 입장·텔레포트 때 초기화하고, 위치 메시지마다 움직인 거리만큼 쓴다 */
        final MoveBudget move = new MoveBudget(MAX_SPEED, MOVE_SLACK);
        long nextChatAt = Long.MIN_VALUE;
        /** 움직이는 발판 위에 서 있으면 그 발판. 아니면 null */
        Riding riding;
        /** 이때까지 새 위치가 오지 않으면 발판에서 내린 것으로 본다. 탭을 숨기면 위치가 오지 않는다 */
        long ridingUntil;
        /** 아직 화면에 보내지 않은 속도 바꾸기 메시지. 없으면 null */
        ObjectNode newMovement;
        /** 아직 화면에 보내지 않은 튕기는 힘. 없으면 0 */
        double newLaunch;
        /** 답을 기다리는 질문. 없으면 null */
        Question question;
        /** 질문에 고른 답. 아직 스크립트에 알리지 않은 것만 있다. 없으면 null */
        Integer answer;
        /** 아직 화면에 보내지 않은 질문 메시지. 없으면 null */
        ObjectNode newQuestion;
        /** 화면 위쪽에 떠 있는 글자와, 그중 마지막으로 화면에 보낸 값 */
        String screenText = "";
        String sentScreenText = "";
        /** 키 → 이 플레이어에게만 보일 설명. 빈 글자면 숨긴다. 들어 있지 않은 키는 모두의 설명을 따른다 */
        final Map<String, String> keyLabels = new HashMap<>();
        boolean keyLabelsDirty;
        /** 마지막으로 화면에 보낸 키 설명 전체 */
        ArrayNode sentKeyLabels;
        long nextClickAt = Long.MIN_VALUE;
        /** 키 → 그 키를 다시 받는 시각. 스크립트가 받는 키만 들어간다 */
        final Map<String, Long> nextKeyAt = new HashMap<>();
        /** 답을 받지 못한 ping 수. 무엇이든 받으면 0 으로 되돌린다 */
        int missedPings;
        /** 스크립트가 정한 되살아날 자리. 없으면 null 이고 시작 지점에서 되살아난다 */
        double[] respawnPosition;
        /** 되살아났는데 아직 스크립트에 알리지 않았는지 */
        boolean respawned;
        /** touch 를 보냈고 아직 touchEnded 를 보내지 않은 블록. 순간이동해도 비우지 않아야 다음 틱에 끝을 알린다 */
        Set<String> touching = new HashSet<>();
        Map<String, JsonNode> stats = new LinkedHashMap<>();
        /** 가진 이 게임 상품의 코드 */
        final Set<String> owned = new HashSet<>();
        /** 화면에 구매 확인 창이 떠 있는지 */
        boolean purchaseOpen;
        long nextPurchaseAt = Long.MIN_VALUE;

        /** 지금 크기에서 캐릭터 상자의 반 크기 */
        double[] half() {
            return new double[] {PLAYER_HALF[0] * bodyScale, PLAYER_HALF[1] * bodyScale, PLAYER_HALF[2] * bodyScale};
        }

        /** 질문이 끝나거나 바뀔 때, 이미 눌렀지만 스크립트에 알리지 않은 답을 꺼낸다. 방이 입력을 쉬는 동안에도 누른 답을 버리지 않으려는 것이다. 없으면 -1 */
        int takeAnswer() {
            int taken = answer == null ? -1 : answer;
            answer = null;
            return taken;
        }
    }

    static final class Timer {
        long dueAt;
        final long periodMs;

        Timer(long dueAt, long periodMs) {
            this.dueAt = dueAt;
            this.periodMs = periodMs;
        }
    }
}
