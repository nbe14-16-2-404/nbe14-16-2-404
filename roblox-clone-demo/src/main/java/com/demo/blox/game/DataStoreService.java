package com.demo.blox.game;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 게임별 키-값 저장소. 로블록스의 DataStoreService 에 해당한다.
 *
 * <p>회원(게임 제작자)은 DB 를 직접 만들지 않고, 스크립트에서 datastore.get / set 만 부른다.
 * 값은 JSON 문자열로 data/stores/{storeId}.json 에 저장한다.
 * 테스트 플레이(draft)와 공개 게임(live)은 저장소를 나눠서, 테스트가 실제 플레이어 기록을 더럽히지 않게 한다.
 */
@Component
public class DataStoreService {

    static final int MAX_KEYS = 1000;
    static final int MAX_VALUE_CHARS = 4000;

    private final ObjectMapper mapper;
    private final Path dir;
    private final Map<String, Map<String, String>> stores = new ConcurrentHashMap<>();

    public DataStoreService(ObjectMapper mapper, @Value("${blox.data-dir}") String dataDir) {
        this.mapper = mapper;
        this.dir = Path.of(dataDir, "stores");
    }

    public synchronized String get(String storeId, String key) {
        return store(storeId).get(key);
    }

    /** @return 저장했으면 null, 아니면 실패 이유 */
    public synchronized String set(String storeId, String key, String json) {
        if (key.isEmpty() || key.length() > 100) return "키는 1~100자여야 합니다";
        if (json.length() > MAX_VALUE_CHARS) return "값이 너무 큽니다 (최대 " + MAX_VALUE_CHARS + "자)";
        Map<String, String> s = store(storeId);
        if (!s.containsKey(key) && s.size() >= MAX_KEYS) return "저장소 키 개수 한도(" + MAX_KEYS + ")를 넘었습니다";
        s.put(key, json);
        try {
            Files.createDirectories(dir);
            mapper.writeValue(dir.resolve(storeId + ".json").toFile(), s);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return null;
    }

    public synchronized void delete(String storeId) {
        try {
            Files.deleteIfExists(dir.resolve(storeId + ".json"));
            stores.remove(storeId);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Map<String, String> store(String storeId) {
        return stores.computeIfAbsent(storeId, id -> {
            Path f = dir.resolve(id + ".json");
            if (!Files.exists(f)) return new LinkedHashMap<>();
            return mapper.readValue(f.toFile(), new TypeReference<LinkedHashMap<String, String>>() {
            });
        });
    }
}
