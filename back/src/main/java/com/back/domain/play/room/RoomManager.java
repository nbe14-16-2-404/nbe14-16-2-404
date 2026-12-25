package com.back.domain.play.room;

import com.back.domain.friend.friendship.dto.PlayingGameDto;
import com.back.domain.play.datastore.DataStore;
import com.back.domain.play.datastore.DataStoreScope;
import com.back.domain.play.datastore.DataStoreService;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.event.GameHiddenEvent;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.http.HttpGateway;
import com.back.domain.play.scripterror.ScriptErrorService;
import com.back.domain.play.secret.GameSecretService;
import com.back.domain.play.vocabulary.PlayVocabularyService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.service.ProductService;
import com.back.domain.shop.purchase.event.ProductPurchasedEvent;
import com.back.domain.shop.purchase.service.PurchaseService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 게임 서버(방)를 필요할 때 만들고, 아무도 없으면 닫는다. 로블록스의 서버 배정을 아주 단순하게 줄인 것.
 * <p>
 * 한 게임 버전에 방을 여러 개 둔다. 방 키는 "{게임 id}:v{발행 버전}:{방 번호}"이다.
 * 들어올 때 같은 버전에서 빈자리가 있는 방 중 가장 많이 찬 방에 넣고, 빈자리가 없으면 새 방을 연다.
 * 방 인원은 게임의 maxPlayers(기본 12명)까지다. 방마다 맵·플레이어·스크립트는 따로이고,
 * 게임 저장소(DataStore)는 같은 게임의 방끼리 함께 쓴다.
 * <p>
 * 새로 발행하면 다음 입장부터 새 버전 방에 들어가고, 옛 버전 방은 마지막 사람이 나가면 닫힌다.
 * <p>
 * 테스트 플레이(초안) 방은 키가 "{게임 id}:draft:{초안 저장 시각}:{방 번호}"이고, 초안 맵(version 0)과 초안 저장소(DRAFT)를 쓴다.
 * 초안을 저장하면 다음 입장부터 새 초안 방이 열린다. (저장 전 맵·스크립트를 계속 쓰지 않게) 옛 초안 방은 마지막 사람이 나가면 닫힌다.
 * 게임 주인만 들어오므로(입장권을 발급할 때 확인) 공개 목록의 플레이 인원에는 세지 않는다.
 * 운영자가 비공개로 바꾸거나 제작자가 공개를 내려도 초안 방은 닫지 않는다. 주인이 고쳐서 확인할 수 있어야 하기 때문이다.
 * <p>
 * 수업용 비공개 방은 키가 "{게임 id}:v{발행 버전}:p{방 번호}"이고, 만들 때 6자리 방 코드를 준다. 코드를 아는 사람만 들어온다.
 * 빈자리 자동 배정과 같이 하기(친구 목록의 플레이 중인 게임)에는 나오지 않는다.
 * 만든 사람이 나가도 닫지 않고, 아무도 없는 채로 {@link #privateRoomEmptyGraceMs} 가 지나면 닫는다.
 * 같은 버전의 방이라 게임이 비공개로 바뀌면 함께 닫힌다.
 * 전체 방 수 상한(WORD-105)은 아직 없다.
 */
@Component
@Slf4j
public class RoomManager {

    /**
     * 같은 버전에 열자마자 멈춘 방이 이만큼 있으면 더 열지 않고 그 방에 넣는다.
     * 시작하거나 들어올 때마다 멈추는 게임은 새 방도 바로 멈추므로, 들어오는 사람마다 방이 하나씩 생기는 것을 막는다.
     * 플레이하다 멈춘 방은 세지 않는다. 새 방은 정상으로 돌 수 있다.
     */
    static final int MAX_ROOMS_STOPPED_AT_FIRST_JOIN = 3;

    static final CloseStatus GAME_HIDDEN = CloseStatus.POLICY_VIOLATION.withReason("이 게임이 비공개로 바뀌었습니다");

    private final Map<String, Room> rooms = new HashMap<>();
    /** 방 코드 → 비공개 방. 방이 닫히면 지운다 */
    private final Map<String, Room> privateRooms = new HashMap<>();
    /** "{회원 id}:{게임 id}" → 그 회원이 그 게임에 마지막으로 연 비공개 방. 한 사람이 방을 끝없이 열지 못하게 한다. 방이 닫히면 지운다 */
    private final Map<String, Room> privateRoomByOwner = new HashMap<>();
    /** 비공개 방이 아무도 없는 채로 이만큼(밀리초) 지나면 닫는다. 테스트에서 줄인다 */
    volatile long privateRoomEmptyGraceMs = 10 * 60 * 1000;
    /** 살아 있는지 묻는 ping 을 보내는 간격(밀리초). 테스트에서 줄인다 */
    volatile long pingIntervalMs = 10_000;
    private final SecureRandom random = new SecureRandom();
    /**
     * 게임 id -> 비공개로 방을 닫은 횟수. 입장을 준비하는 사이 바뀌었으면 공개 여부를 다시 확인한다.
     * 공개 내리기는 제작자가 얼마든지 부를 수 있으므로, 다른 게임의 입장까지 다시 하지 않게 게임마다 센다.
     */
    private final Map<Long, Integer> hideCounts = new HashMap<>();
    /** 방 번호. 락 안에서만 올린다. 서버가 켜져 있는 동안 같은 번호를 다시 쓰지 않는다 */
    private long roomSeq;
    private final GameAppService gameAppService;
    private final GameAppRepository gameAppRepository;
    private final GameSecretService gameSecretService;
    private final DataStoreService dataStoreService;
    private final HttpGateway gateway;
    private final ObjectMapper mapper;
    private final PlayVocabularyService vocabularyService;
    private final ProductService productService;
    private final PurchaseService purchaseService;
    private final ScriptErrorService scriptErrorService;

    public RoomManager(GameAppService gameAppService, GameAppRepository gameAppRepository, GameSecretService gameSecretService,
                       DataStoreService dataStoreService, HttpGateway gateway, ObjectMapper mapper,
                       PlayVocabularyService vocabularyService, ProductService productService,
                       PurchaseService purchaseService, ScriptErrorService scriptErrorService) {
        this.gameAppService = gameAppService;
        this.gameAppRepository = gameAppRepository;
        this.gameSecretService = gameSecretService;
        this.dataStoreService = dataStoreService;
        this.gateway = gateway;
        this.mapper = mapper;
        this.vocabularyService = vocabularyService;
        this.productService = productService;
        this.purchaseService = purchaseService;
        this.scriptErrorService = scriptErrorService;
    }

    /**
     * 게임 방에 들어간다. 그 버전에 빈자리가 있는 방이 없으면 새로 연다.
     * 누가 어느 게임에 들어가는지는 입장권에서 꺼낸 값이다. 초안 방은 입장권을 발급할 때 게임 주인인지 확인했다.
     *
     * @param draft    테스트 플레이(초안) 방이면 true
     * @param memberId 들어오는 회원. 방에서 단어장을 저장하고 구매를 알릴 때 쓴다
     * @throws java.util.NoSuchElementException 없는 게임이거나, (초안이 아닌데) 발행 전이거나 비공개 처리된 게임
     */
    public Room join(long gameAppId, boolean draft, WebSocketSession session, String name, long memberId) {
        Set<String> owned = purchaseService.findOwnedProductCodes(memberId, gameAppId);
        while (true) {
            Room room = tryJoin(gameAppId, draft, session, name, memberId, owned);
            if (room != null) {
                sendMissedPurchases(room, memberId, owned);
                return room;
            }
        }
    }

    /**
     * 빈자리를 고르지 않고 정해진 방(roomId)에 들어간다. 같이 하기(친구가 있는 공개 방)와 비공개 방(방 코드)에서 쓴다.
     * 입장권을 줄 때 친구가 있는지, 코드가 맞는지 확인했다. 입장권을 받은 뒤 30초 사이에 방이 꽉 찼거나 닫혔을 수 있어 여기서 다시 본다.
     *
     * @param privateRoom 비공개 방 입장권이면 true. 입장권의 종류와 방의 종류가 같아야 들어간다
     * @throws java.util.NoSuchElementException 없는 게임이거나, 발행 전이거나 비공개 처리된 게임
     * @throws RoomGoneException                그 방이 닫혔거나 이 게임의 그 종류의 방이 아님
     * @throws RoomFullException                그 방의 자리가 다 참
     */
    public Room joinRoom(long gameAppId, String roomId, boolean privateRoom, WebSocketSession session, String name, long memberId) {
        // DB를 읽으므로 락 밖에서 한다
        int maxPlayers = gameAppService.findPublished(gameAppId).getMaxPlayers();
        Set<String> owned = purchaseService.findOwnedProductCodes(memberId, gameAppId);

        Room room;
        synchronized (this) {
            room = rooms.get(roomId);
            if (!isOpenRoom(room, gameAppId) || room.isPrivate() != privateRoom) throw new RoomGoneException();
            if (room.seats >= maxPlayers) throw new RoomFullException();
            enter(room, session, name, memberId, owned);
        }
        sendMissedPurchases(room, memberId, owned);
        return room;
    }

    /**
     * 가진 상품(owned)을 읽은 뒤 방에 들어가기 전에 끝난 구매를 알린다. 그 구매의 알림은 아직 방에 없던 회원을 찾지 못했다.
     * 이미 방에 들어갔으므로, 여기서 실패해도 입장은 그대로 둔다. (다시 들어오면 가진 것으로 나온다)
     */
    private void sendMissedPurchases(Room room, long memberId, Set<String> owned) {
        try {
            for (String code : purchaseService.findOwnedProductCodes(memberId, room.gameAppId()))
                if (!owned.contains(code)) room.enqueuePurchase(memberId, code);
        } catch (RuntimeException e) {
            log.warn("입장하는 사이에 산 상품을 확인하지 못했습니다: room={}, member={}", room.key, memberId, e);
        }
    }

    /**
     * 같이 하기 입장권을 주기 전에 확인한다. 그 방이 이 게임의 열린 공개 방이고 friendIds 중 누가 지금 있는지, 자리가 남았는지 본다.
     * 테스트 플레이 방은 주인만 들어가므로 같이 하기로 들어갈 수 없다.
     */
    public synchronized FriendRoomCheck checkFriendRoom(long gameAppId, String roomId, Collection<Long> friendIds, int maxPlayers) {
        Room room = rooms.get(roomId);
        if (!isOpenPublicRoom(room, gameAppId) || friendIds.stream().noneMatch(room::hasMember)) return FriendRoomCheck.NO_FRIEND;
        if (room.seats >= maxPlayers) return FriendRoomCheck.FULL;
        return FriendRoomCheck.OK;
    }

    /** 락 안에서만 부른다. 비공개 방은 코드로만 들어가므로 같이 하기로 들어갈 수 없다 */
    private static boolean isOpenPublicRoom(Room room, long gameAppId) {
        return isOpenRoom(room, gameAppId) && !room.isPrivate();
    }

    /** 락 안에서만 부른다. 그 게임의 열린 발행본 방(공개·비공개)인지. 테스트 플레이 방은 주인만 들어가므로 아니다 */
    private static boolean isOpenRoom(Room room, long gameAppId) {
        return room != null && !room.closed && !room.isDraft() && room.gameAppId() == gameAppId;
    }

    /**
     * 수업용 비공개 방을 연다. 아무도 없는 채로 열리고, 돌려준 방 코드를 아는 사람만 들어온다.
     * 공개 게임이면 누구나(로그인한 회원) 만들 수 있다. 선생님이 다른 사람이 만든 게임으로도 수업할 수 있게 한다.
     * <p>
     * 방마다 스크립트 실행기가 메모리를 쓰므로, 한 회원은 한 게임에 비공개 방을 하나만 연다.
     * 이미 연 방이 아직 열려 있으면 새로 열지 않고 그 방(같은 코드)을 돌려준다.
     * 다만 게임을 새로 발행한 뒤 그 방이 비어 있으면 새 버전의 방을 연다. 사람이 있으면 수업 중이므로 코드를 바꾸지 않는다.
     * 회원 한 명이 여는 비공개 방 전체 수의 상한은 방 상한 작업에서 넣는다.
     *
     * @throws java.util.NoSuchElementException 없는 게임이거나, 발행 전이거나 비공개 처리된 게임
     */
    public PrivateRoom createPrivateRoom(long gameAppId, long memberId) {
        while (true) {
            PrivateRoom created = tryCreatePrivateRoom(gameAppId, memberId);
            if (created != null) return created;
        }
    }

    /** @return 준비하는 사이 이 게임이 비공개로 바뀌었으면 null. 처음부터 다시 해야 한다 */
    private PrivateRoom tryCreatePrivateRoom(long gameAppId, long memberId) {
        int hideCountBefore;
        synchronized (this) {
            hideCountBefore = hideCounts.getOrDefault(gameAppId, 0);
        }
        // 비공개로 바뀐 게임이면 이미 연 방이 있어도 404-1 이어야 하므로 공개 여부부터 본다
        GameApp gameApp = gameAppService.findPublished(gameAppId);
        int version = gameApp.getPublishedVersion();
        String ownerKey = memberId + ":" + gameAppId;
        synchronized (this) {
            PrivateRoom existing = findOpenPrivateRoom(ownerKey, version);
            if (existing != null) return existing;
        }
        // DB를 읽으므로 락 밖에서 준비한다. (tryJoin 과 같은 이유)
        Place place = gameAppService.loadPlace(gameAppId, version);
        HttpGateway.Grant grant = new HttpGateway.Grant(gameAppId, gameAppService.findAllowedHosts(gameAppId, version),
                gameSecretService.decryptAll(gameAppId));
        List<Product> products = productService.findGameProducts(gameAppId);
        DataStore store = dataStoreService.open(gameAppId, DataStoreScope.LIVE);

        synchronized (this) {
            if (hideCounts.getOrDefault(gameAppId, 0) != hideCountBefore) {
                dataStoreService.close(gameAppId, DataStoreScope.LIVE);
                return null;
            }
            // 준비하는 사이 같은 회원의 다른 요청(두 번 누름)이 먼저 방을 열었으면 그 방을 주고, 받아 온 저장소는 돌려준다
            PrivateRoom existing = findOpenPrivateRoom(ownerKey, version);
            if (existing != null) {
                dataStoreService.close(gameAppId, DataStoreScope.LIVE);
                return existing;
            }
            closeStoppedPrivateRoom(privateRoomByOwner.get(ownerKey));
            String code = newRoomCode();
            String key = gameAppId + ":v" + version + ":p" + (++roomSeq);
            Room room = openRoom(key, gameApp, version, false, true, place, grant, products, store, DataStoreScope.LIVE);
            privateRooms.put(code, room);
            privateRoomByOwner.put(ownerKey, room);
            return new PrivateRoom(key, code);
        }
    }

    /**
     * 락 안에서만 부른다. 그 회원이 그 게임에 연 비공개 방을 다시 줄지 정한다. 새로 열어야 하면 null
     * <p>
     * 지금 발행 버전의 방이면 그 방을 준다. 그사이 다시 발행했더라도 사람이 있으면 수업 중이므로 그 방을 준다.
     * 옛 버전 방이 비어 있으면 null 을 돌려 고친 맵으로 새 방을 열게 한다. 옛 방은 비어 있으므로 정해진 시간 뒤 닫힌다.
     * 스크립트가 멈춘 방은 사람이 있어도 더 진행되지 않으므로, 새 방을 열어 새 코드를 나눠 줄 수 있게 null 을 돌린다.
     */
    private PrivateRoom findOpenPrivateRoom(String ownerKey, int version) {
        Room room = privateRoomByOwner.get(ownerKey);
        if (room == null || room.closed || room.isScriptStopped()) return null;
        boolean oldVersion = !room.key.startsWith(room.gameAppId() + ":v" + version + ":");
        if (oldVersion && room.seats == 0) return null;
        for (Map.Entry<String, Room> e : privateRooms.entrySet()) {
            if (e.getValue() == room) return new PrivateRoom(room.key, e.getKey());
        }
        return null;
    }

    /**
     * 락 안에서만 부른다. 새 방으로 바꿔 줄 멈춘 방이 비어 있으면 바로 닫는다.
     * 정해진 시간까지 두면, 시작하자마자 멈추는 게임에서 방 만들기를 누를 때마다 방이 쌓인다.
     */
    private void closeStoppedPrivateRoom(Room room) {
        if (room == null || room.closed || !room.isScriptStopped() || room.seats > 0) return;
        room.closed = true;
        rooms.remove(room.key);
        room.shutdown(CloseStatus.NORMAL);
    }

    /**
     * 비공개 방 입장권을 주기 전에 확인한다. 그 게임의 열린 비공개 방의 코드인지, 자리가 남았는지 본다.
     * 코드는 대소문자를 가리지 않는다.
     */
    public synchronized PrivateRoomCheck checkPrivateRoom(long gameAppId, String code, int maxPlayers) {
        Room room = privateRooms.get(code.strip().toUpperCase(Locale.ROOT));
        if (!isOpenRoom(room, gameAppId)) return new PrivateRoomCheck(PrivateRoomCheck.Result.NOT_FOUND, null);
        if (room.seats >= maxPlayers) return new PrivateRoomCheck(PrivateRoomCheck.Result.FULL, null);
        return new PrivateRoomCheck(PrivateRoomCheck.Result.OK, room.key);
    }

    /** 락 안에서만 부른다. 지금 열린 비공개 방과 겹치지 않는 방 코드 */
    private String newRoomCode() {
        while (true) {
            StringBuilder code = new StringBuilder(ROOM_CODE_LENGTH);
            for (int i = 0; i < ROOM_CODE_LENGTH; i++) code.append(ROOM_CODE_CHARS.charAt(random.nextInt(ROOM_CODE_CHARS.length())));
            if (!privateRooms.containsKey(code.toString())) return code.toString();
        }
    }

    /** 비공개 방 코드 길이 */
    static final int ROOM_CODE_LENGTH = 6;
    /** 비공개 방 코드에 쓰는 글자. 칠판에 적거나 불러 줄 때 헷갈리는 0·O·1·I·L 은 뺐다 */
    static final String ROOM_CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    /** 만든 비공개 방. roomId 는 방 키, code 는 학생들에게 나눠 주는 6자리 코드 */
    public record PrivateRoom(String roomId, String code) {
    }

    /** 비공개 방 입장권을 주기 전에 확인한 결과. OK 일 때만 roomId 가 있다 */
    public record PrivateRoomCheck(Result result, String roomId) {
        public enum Result {
            OK,
            /** 그 코드의 방이 없거나 닫혔거나 다른 게임의 방이다 */
            NOT_FOUND,
            /** 방 인원이 다 찼다 */
            FULL
        }
    }

    /** 같이 하기 입장권을 주기 전에 확인한 결과 */
    public enum FriendRoomCheck {
        OK,
        /** 그 방이 없거나 닫혔거나, 지금 그 방에 친구가 없다 */
        NO_FRIEND,
        /** 방 인원이 다 찼다 */
        FULL
    }

    /** 정해진 방(같이 하기·비공개 방)으로 들어가려던 방이 입장권을 받은 뒤 닫혔다 */
    static class RoomGoneException extends RuntimeException {
    }

    /** 정해진 방(같이 하기·비공개 방)으로 들어가려던 방이 그사이 꽉 찼다 */
    static class RoomFullException extends RuntimeException {
    }

    /** @return 준비하는 사이 이 게임이 비공개로 바뀌었으면 null. 처음부터 다시 해야 한다 */
    private Room tryJoin(long gameAppId, boolean draft, WebSocketSession session, String name, long memberId,
                         Set<String> owned) {
        int hideCountBefore;
        synchronized (this) {
            hideCountBefore = hideCounts.getOrDefault(gameAppId, 0);
        }
        // 어느 버전의 방인지 먼저 정한다. DB를 읽으므로 락 밖에서 한다.
        GameApp gameApp = draft ? gameAppRepository.findById(gameAppId).orElseThrow() : gameAppService.findPublished(gameAppId);
        int version = draft ? 0 : gameApp.getPublishedVersion();
        String keyPrefix = draft
                ? gameAppId + ":draft:" + gameAppService.findDraftSavedAt(gameAppId) + ":"
                : gameAppId + ":v" + version + ":";
        DataStoreScope scope = draft ? DataStoreScope.DRAFT : DataStoreScope.LIVE;
        int maxPlayers = gameApp.getMaxPlayers();

        synchronized (this) {
            Room room = findVacantRoom(keyPrefix, maxPlayers);
            if (room != null) return enter(room, session, name, memberId, owned);
        }

        // 방을 새로 연다. 맵·비밀키·상품·저장소도 DB를 읽으므로 락 밖에서 준비한다.
        // 락 안에서 읽으면 DB가 느릴 때 다른 게임의 입장까지 모두 기다리게 된다.
        Place place = gameAppService.loadPlace(gameAppId, version);
        List<String> allowedHosts = gameAppService.findAllowedHosts(gameAppId, version);
        HttpGateway.Grant grant = new HttpGateway.Grant(gameAppId, allowedHosts, gameSecretService.decryptAll(gameAppId));
        List<Product> products = productService.findGameProducts(gameAppId);
        DataStore store = dataStoreService.open(gameAppId, scope);
        if (draft) {
            // 준비하는 사이 주인이 게임을 지웠을 수 있다. 저장소를 연 뒤에 확인해야, 그 뒤의 삭제는 열린 저장소를 보고 거절된다.
            try {
                gameAppService.checkExists(gameAppId);
            } catch (RuntimeException e) {
                dataStoreService.close(gameAppId, scope);
                throw e;
            }
        }

        synchronized (this) {
            if (hideCounts.getOrDefault(gameAppId, 0) != hideCountBefore) {
                dataStoreService.close(gameAppId, scope);
                return null;
            }
            // 준비하는 사이 다른 사람이 연 방에 빈자리가 생겼으면 그 방에 들어가고, 받아 온 저장소는 돌려준다.
            Room existing = findVacantRoom(keyPrefix, maxPlayers);
            if (existing != null) {
                dataStoreService.close(gameAppId, scope);
                return enter(existing, session, name, memberId, owned);
            }

            String key = keyPrefix + (++roomSeq);
            Room room = openRoom(key, gameApp, version, draft, false, place, grant, products, store, scope);
            return enter(room, session, name, memberId, owned);
        }
    }

    /** 락 안에서만 부른다. 준비한 맵·상품·저장소로 방을 만들어 목록에 넣는다 */
    private Room openRoom(String key, GameApp gameApp, int version, boolean draft, boolean privateRoom, Place place,
                          HttpGateway.Grant grant, List<Product> products, DataStore store, DataStoreScope scope) {
        long gameAppId = gameApp.getId();
        Room[] holder = new Room[1];
        Room room;
        try {
            room = new Room(key, gameApp.getTitle(), draft, privateRoom, privateRoomEmptyGraceMs, pingIntervalMs, place, this,
                    () -> onClosed(holder[0], gameAppId, scope), mapper, store, gateway, grant, vocabularyService,
                    products, error -> scriptErrorService.record(gameAppId, version, error));
        } catch (RuntimeException e) {
            // 방을 만들지 못하면 아무도 저장소를 돌려주지 않으므로 여기서 돌려준다. (열린 채 남지 않게)
            dataStoreService.close(gameAppId, scope);
            throw e;
        }
        holder[0] = room;
        rooms.put(key, room);
        return room;
    }

    /**
     * 넘긴 게임마다 지금 플레이 중인 회원 수. 공개 목록·상세에서 쓴다. ({@link RoomPlayingCounter}) 아무도 없는 게임은 키가 없다.
     * 연결이 아니라 회원을 센다. 탭을 여러 개 열거나, 끊긴 옛 연결이 남은 채 다시 들어와도 한 명이다.
     * 다시 발행하기 전의 옛 버전 방도 더한다. 빼면 다시 발행할 때마다 플레이하던 사람이 사라진 것처럼 보인다.
     * 테스트 플레이(초안) 방과 비공개 방은 공개된 플레이가 아니므로 세지 않는다.
     */
    synchronized Map<Long, Integer> countPlaying(Collection<Long> gameAppIds) {
        Map<Long, Set<Long>> memberIds = new HashMap<>();
        for (Room room : rooms.values()) {
            if (room.closed || room.isDraft() || room.isPrivate() || !gameAppIds.contains(room.gameAppId())) continue;
            memberIds.computeIfAbsent(room.gameAppId(), id -> new HashSet<>()).addAll(room.presentMemberIds());
        }
        Map<Long, Integer> result = new HashMap<>();
        memberIds.forEach((gameAppId, ids) -> {
            if (!ids.isEmpty()) result.put(gameAppId, ids.size());
        });
        return result;
    }

    /** 그 게임의 연결 수(들어오는 중인 것 포함). 모든 버전, 모든 방을 더한다. 테스트에서 쓴다. */
    public synchronized int playerCount(long gameAppId) {
        return seatsByRoom(gameAppId).stream().mapToInt(Integer::intValue).sum();
    }

    /** 그 게임의 방 수. 테스트에서 방이 몇 개 열렸는지 본다. */
    public synchronized int roomCount(long gameAppId) {
        String prefix = gameAppId + ":v";
        return (int) rooms.keySet().stream().filter(key -> key.startsWith(prefix)).count();
    }

    /** 그 게임의 방마다 인원(들어오는 중인 사람 포함). 테스트에서 어느 방도 상한을 넘지 않는지 본다. */
    synchronized List<Integer> seatsByRoom(long gameAppId) {
        String prefix = gameAppId + ":v";
        return rooms.entrySet().stream()
                .filter(e -> e.getKey().startsWith(prefix))
                .map(e -> e.getValue().seats)
                .toList();
    }

    /**
     * 넘긴 회원 중 공개 방에 들어가 있는 회원의 게임과 방. 친구 목록의 "플레이 중인 게임"에서 쓴다. ({@link RoomPlayingGameFinder})
     * 테스트 플레이(초안) 방과 비공개 방은 같이 하기로 따라 들어갈 수 없으므로 넣지 않는다.
     */
    synchronized Map<Long, PlayingGameDto> findPlayingGames(Collection<Long> memberIds) {
        Map<Long, PlayingGameDto> result = new HashMap<>();
        for (Room room : rooms.values()) {
            if (room.closed || room.isDraft() || room.isPrivate()) continue;
            for (Long memberId : memberIds) {
                if (!result.containsKey(memberId) && room.hasMember(memberId))
                    result.put(memberId, new PlayingGameDto(room.gameAppId(), room.title(), room.key));
            }
        }
        return result;
    }

    /** 그 게임의 테스트 플레이 방 키. 테스트에서 같이 하기로 들어갈 수 없는지 볼 때 쓴다 */
    synchronized List<String> draftRoomKeys(long gameAppId) {
        String prefix = gameAppId + ":draft:";
        return rooms.keySet().stream().filter(key -> key.startsWith(prefix)).toList();
    }

    /** 지금 열려 있는 방 수. 테스트와 상한(WORD-105)에서 쓴다. */
    public synchronized int roomCount() {
        return rooms.size();
    }

    /**
     * 락 안에서만 부른다. 같은 버전의 방 중 빈자리가 있는 방을 고른다. 없으면 null
     * <p>
     * 스크립트가 멈춘 방은 건너뛴다. 넣으면 새로 온 사람도, 나갔다 다시 들어온 사람도 진행되지 않는 방에 갇힌다.
     * 다만 열자마자 멈춘 방이 MAX_ROOMS_STOPPED_AT_FIRST_JOIN 개가 되면 새로 열지 않고 그 방에 넣는다.
     * 가장 많이 찬 방을 고른다. 사람이 한 방에 모여야 같이 놀 수 있고, 반쯤 빈 방이 여러 개 생기지 않는다.
     */
    private Room findVacantRoom(String keyPrefix, int maxPlayers) {
        Room best = null;
        Room bestStopped = null;
        int stoppedCount = 0;
        for (Map.Entry<String, Room> e : rooms.entrySet()) {
            Room room = e.getValue();
            if (!e.getKey().startsWith(keyPrefix) || room.closed || room.isPrivate()) continue;
            boolean full = room.seats >= maxPlayers;
            if (room.isStoppedAtFirstJoin()) {
                stoppedCount++;
                if (!full && (bestStopped == null || room.seats > bestStopped.seats)) bestStopped = room;
            }
            if (full || room.isScriptStopped()) continue;
            if (best == null || room.seats > best.seats) best = room;
        }
        return best == null && stoppedCount >= MAX_ROOMS_STOPPED_AT_FIRST_JOIN ? bestStopped : best;
    }

    /**
     * 락 안에서만 부른다. pendingJoins 를 먼저 올려야, 입장 처리 전에 방이 빈 줄 알고 닫히지 않는다.
     * 자리(seats)도 여기서 바로 잡아야, 동시에 여러 명이 와도 방 인원 상한을 넘지 않는다.
     */
    private Room enter(Room room, WebSocketSession session, String name, long memberId, Set<String> owned) {
        room.pendingJoins++;
        room.seats++;
        room.enqueueJoin(session, name, memberId, owned);
        return room;
    }

    /**
     * 운영자가 비공개로 바꿨거나 제작자가 공개를 내린 게임의 방을 모두 닫는다. 비공개가 DB에 커밋된 뒤에 불리므로 그 뒤의 입장은 거절된다.
     * 비공개 요청을 처리하는 스레드에서 불리므로, 방이 닫힐 때까지 기다리지 않는다.
     */
    @TransactionalEventListener
    public void closeRooms(GameHiddenEvent event) {
        String prefix = event.gameAppId() + ":v";
        List<Room> targets = new ArrayList<>();
        synchronized (this) {
            hideCounts.merge(event.gameAppId(), 1, Integer::sum);
            rooms.values().removeIf(room -> {
                // 이미 스스로 닫히는 중인 방은 두면 된다. 여기서 또 닫으면 저장소를 두 번 돌려준다
                if (!room.key.startsWith(prefix) || room.closed) return false;
                room.closed = true; // 이제 아무도 들어오지 못한다
                return targets.add(room);
            });
        }
        targets.forEach(room -> room.shutdown(GAME_HIDDEN));
    }

    /**
     * 구매가 DB에 커밋된 뒤, 그 게임의 방에 알린다. 산 회원이 어느 방에 있는지는 방이 안다.
     * 구매 요청을 처리하는 스레드에서 불리므로 방 루프를 기다리지 않는다.
     */
    @TransactionalEventListener
    public void sendPurchase(ProductPurchasedEvent event) {
        List<Room> targets;
        synchronized (this) {
            targets = rooms.values().stream().filter(room -> room.gameAppId() == event.gameAppId()).toList();
        }
        targets.forEach(room -> room.enqueuePurchase(event.buyerId(), event.productCode()));
    }

    /** 방이 닫힐 때 방 루프에서 불린다. */
    private void onClosed(Room room, long gameAppId, DataStoreScope scope) {
        synchronized (this) {
            rooms.remove(room.key, room);
            privateRooms.values().remove(room);
            privateRoomByOwner.values().remove(room);
        }
        // 남은 저장을 DB에 쓰므로 락 밖에서 한다.
        dataStoreService.close(gameAppId, scope);
    }
}
