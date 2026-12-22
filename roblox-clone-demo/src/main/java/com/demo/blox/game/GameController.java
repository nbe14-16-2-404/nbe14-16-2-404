package com.demo.blox.game;

import com.demo.blox.room.RoomManager;
import com.demo.blox.script.ServerScript;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 게임 목록, 만들기, 에디터 저장, 발행 API.
 *
 * <p>데모라서 로그인·권한이 없다. 누구나 아무 게임이나 편집할 수 있다.
 */
@RestController
public class GameController {

    private final GameStore store;
    private final RoomManager rooms;
    private final SecretStore secrets;
    private final DataStoreService stores;

    public GameController(GameStore store, RoomManager rooms, SecretStore secrets, DataStoreService stores) {
        this.store = store;
        this.rooms = rooms;
        this.secrets = secrets;
        this.stores = stores;
    }

    public record GameSummary(long id, String title, String description, String dimension,
                              boolean published, int version, int playing, long updatedAt) {
    }

    @GetMapping("/api/games")
    public List<GameSummary> list() {
        return store.list().stream().map(g -> new GameSummary(
                g.id, g.title, g.description, g.draft.dimension, g.published != null, g.version,
                rooms.playerCount(g.id, false), g.updatedAt)).toList();
    }

    @GetMapping("/api/games/{id}")
    public GameRecord get(@PathVariable long id) {
        return find(id);
    }

    public record CreateRequest(String title, String dimension) {
    }

    /** 새 게임은 바닥판 + 스폰 지점 + 기본 스크립트가 들어간 템플릿으로 시작한다 (로블록스의 Baseplate 템플릿). */
    @PostMapping("/api/games")
    public Map<String, Long> create(@RequestBody CreateRequest req) {
        String title = req.title() == null || req.title().isBlank() ? "이름 없는 게임" : req.title().strip();
        if (title.length() > 40) title = title.substring(0, 40);
        boolean is2d = "2d".equals(req.dimension());

        Place place = new Place();
        place.dimension = is2d ? "2d" : "3d";
        Part base = new Part();
        base.id = "base";
        base.name = "Baseplate";
        base.position = new double[] {0, -0.5, 0};
        base.size = is2d ? new double[] {80, 1, 8} : new double[] {80, 1, 80};
        base.color = "#5b8c3a";
        Part spawn = new Part();
        spawn.id = "spawn";
        spawn.name = "SpawnLocation";
        spawn.kind = Part.KIND_SPAWN;
        spawn.position = new double[] {0, 0.25, 0};
        spawn.size = new double[] {6, 0.5, is2d ? 4 : 6};
        spawn.color = "#dfe6e9";
        place.parts.add(base);
        place.parts.add(spawn);
        place.script = """
                // 서버에서 실행되는 스크립트입니다. (GraalJS)
                players.onJoin((player) => {
                  player.message('어서 오세요, ' + player.name + '님!');
                });
                """;
        return Map.of("id", store.create(title, "", place).id);
    }

    public record SaveRequest(String title, String description, Place place, List<String> allowedHosts) {
    }

    public record SaveResult(boolean ok, String scriptError) {
    }

    /** 에디터 저장. 스크립트 문법 오류가 있어도 저장은 하고, 오류를 알려준다. */
    @PutMapping("/api/games/{id}/draft")
    public SaveResult saveDraft(@PathVariable long id, @RequestBody SaveRequest req) {
        GameRecord g = find(id);
        if (req.place() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "place 가 없습니다");
        if (req.place().parts.size() > 2000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "블록은 2000개까지입니다");
        if (req.title() != null && !req.title().isBlank()) g.title = req.title().strip();
        if (req.description() != null) g.description = req.description();
        if (req.allowedHosts() != null) g.allowedHosts = cleanHosts(req.allowedHosts());
        req.place().normalize();
        g.draft = req.place();
        g.updatedAt = System.currentTimeMillis();
        store.save(g);
        return new SaveResult(true, ServerScript.checkSyntax(g.draft.script));
    }

    /** 발행: draft 를 그대로 복사해 공개 버전으로 만든다. 이미 돌고 있는 공개 방은 다음에 새로 열릴 때부터 새 버전을 쓴다. */
    @PostMapping("/api/games/{id}/publish")
    public Map<String, Object> publish(@PathVariable long id) {
        GameRecord g = find(id);
        String err = ServerScript.checkSyntax(g.draft.script);
        if (err != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "스크립트 문법 오류가 있어 발행할 수 없습니다: " + err);
        g.published = g.draft.copy();
        g.version++;
        g.publishedAt = g.updatedAt = System.currentTimeMillis();
        store.save(g);
        return Map.of("version", g.version);
    }

    /**
     * 발행한 적 없는 게임만 지운다. 공개된 게임은 플레이하던 사람이 있을 수 있어 막는다.
     *
     * <p>지운 번호를 새 게임이 다시 쓸 수 있으므로, 비밀키와 저장값도 함께 지워야 새 게임으로 넘어가지 않는다.
     */
    @DeleteMapping("/api/games/{id}")
    public void delete(@PathVariable long id) {
        GameRecord g = find(id);
        if (g.published != null) throw new ResponseStatusException(HttpStatus.CONFLICT, "발행한 게임은 삭제할 수 없습니다");
        if (rooms.playerCount(id, true) > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "테스트 플레이 중인 게임입니다");
        store.delete(id);
        secrets.deleteAll(id);
        stores.delete(id + "-draft");
        stores.delete(id + "-live");
    }

    // ---------------------------------------------------------------- 비밀키 (값은 쓰기만 가능, 이름만 조회)

    @GetMapping("/api/games/{id}/secrets")
    public List<String> secretNames(@PathVariable long id) {
        find(id);
        return secrets.names(id);
    }

    public record SecretValue(String value) {
    }

    @PutMapping("/api/games/{id}/secrets/{name}")
    public List<String> putSecret(@PathVariable long id, @PathVariable String name, @RequestBody SecretValue body) {
        find(id);
        if (!name.matches(SecretStore.NAME_PATTERN)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀키 이름은 대문자·숫자·_ 만 (예: STDICT_KEY)");
        }
        if (body.value() == null || body.value().isBlank() || body.value().length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "값은 1~500자여야 합니다");
        }
        secrets.put(id, name, body.value().strip());
        return secrets.names(id);
    }

    @DeleteMapping("/api/games/{id}/secrets/{name}")
    public List<String> deleteSecret(@PathVariable long id, @PathVariable String name) {
        find(id);
        secrets.put(id, name, null);
        return secrets.names(id);
    }

    private static List<String> cleanHosts(List<String> raw) {
        List<String> out = new ArrayList<>();
        for (String h : raw) {
            if (h == null) continue;
            String host = h.strip().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceFirst("/.*$", "");
            if (host.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+") && !out.contains(host) && out.size() < 10) out.add(host);
        }
        return out;
    }

    private GameRecord find(long id) {
        return store.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "게임이 없습니다"));
    }
}
