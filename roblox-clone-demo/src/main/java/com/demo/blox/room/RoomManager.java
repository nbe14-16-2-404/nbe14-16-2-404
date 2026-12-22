package com.demo.blox.room;

import com.demo.blox.game.DataStoreService;
import com.demo.blox.game.GameRecord;
import com.demo.blox.game.GameStore;
import com.demo.blox.game.Place;
import com.demo.blox.game.SecretStore;
import com.demo.blox.net.HttpGateway;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

/**
 * 게임 서버(방)를 필요할 때 만들고, 아무도 없으면 닫는다. 로블록스의 서버 배정(매치메이킹)을 아주 단순하게 줄인 것.
 *
 * <p>방 키
 * <ul>
 *   <li>공개 게임: "{id}:v{version}" → 같은 버전을 플레이하는 사람은 모두 같은 방. 새로 발행하면 새 방이 열린다.</li>
 *   <li>테스트 플레이: "{id}:draft:{저장시각}" → 에디터에서 저장할 때마다 새 방. 고친 맵으로 바로 테스트할 수 있다.</li>
 * </ul>
 * 데모라서 방 인원 제한·여러 서버 분산은 없다.
 */
@Component
public class RoomManager {

    private final Map<String, Room> rooms = new HashMap<>();
    private final GameStore games;
    private final DataStoreService stores;
    private final ObjectMapper mapper;
    private final SecretStore secrets;
    private final HttpGateway gateway;

    public RoomManager(GameStore games, DataStoreService stores, ObjectMapper mapper, SecretStore secrets, HttpGateway gateway) {
        this.games = games;
        this.stores = stores;
        this.mapper = mapper;
        this.secrets = secrets;
        this.gateway = gateway;
    }

    /** @return 들어간 방. 게임이 없거나 발행 전이면 null */
    public synchronized Room join(long gameId, boolean draft, WebSocketSession session, String name) {
        GameRecord g = games.find(gameId).orElse(null);
        if (g == null) return null;
        Place place = draft ? g.draft : g.published;
        if (place == null) return null;
        String key = draft ? gameId + ":draft:" + g.updatedAt : gameId + ":v" + g.version;

        Room room = rooms.get(key);
        if (room == null || room.closed) {
            Room[] holder = new Room[1];
            var grant = new HttpGateway.Grant(gameId, List.copyOf(g.allowedHosts), secrets.all(gameId));
            room = new Room(key, g.title, gameId, draft, place.copy(), this,
                    () -> remove(holder[0]), mapper, stores, gateway, grant);
            holder[0] = room;
            rooms.put(key, room);
        }
        room.pendingJoins++;
        room.enqueueJoin(session, name);
        return room;
    }

    public synchronized int playerCount(long gameId, boolean draft) {
        String prefix = gameId + (draft ? ":draft:" : ":v");
        int n = 0;
        for (Map.Entry<String, Room> e : rooms.entrySet()) {
            if (e.getKey().startsWith(prefix)) n += e.getValue().playerCount();
        }
        return n;
    }

    private synchronized void remove(Room room) {
        rooms.remove(room.key, room);
    }
}
