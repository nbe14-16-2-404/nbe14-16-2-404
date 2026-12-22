package com.demo.blox.game;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 게임별 비밀키(외부 API 키). 제작자가 에디터에서 값을 넣으면 여기 저장되고, 다시 읽어 갈 수는 없다(이름만 보임).
 *
 * <p>스크립트도 실제 값을 받지 못한다. http.secret('NAME') 은 "{{secret:NAME}}" 자리표시자만 돌려주고,
 * HttpGateway 가 허용 도메인으로 요청을 보내기 직전에 실제 값으로 바꾼다.
 *
 * <p>데모라서 평문 파일(data/secrets/{id}.json)에 둔다. 실제로는 암호화 저장(이전 데모의 SecretCipher)이나 비밀 관리 서비스를 써야 한다.
 */
@Component
public class SecretStore {

    public static final String NAME_PATTERN = "[A-Z][A-Z0-9_]{0,39}";

    private final ObjectMapper mapper;
    private final Path dir;
    private final Map<Long, Map<String, String>> cache = new ConcurrentHashMap<>();

    public SecretStore(ObjectMapper mapper, @Value("${blox.data-dir}") String dataDir) {
        this.mapper = mapper;
        this.dir = Path.of(dataDir, "secrets");
    }

    public synchronized List<String> names(long gameId) {
        return List.copyOf(load(gameId).keySet());
    }

    public synchronized Map<String, String> all(long gameId) {
        return Map.copyOf(load(gameId));
    }

    public synchronized void put(long gameId, String name, String value) {
        Map<String, String> m = load(gameId);
        if (value == null || value.isEmpty()) m.remove(name);
        else m.put(name, value);
        try {
            Files.createDirectories(dir);
            mapper.writeValue(dir.resolve(gameId + ".json").toFile(), m);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized void deleteAll(long gameId) {
        try {
            Files.deleteIfExists(dir.resolve(gameId + ".json"));
            cache.remove(gameId);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Map<String, String> load(long gameId) {
        return cache.computeIfAbsent(gameId, id -> {
            Path f = dir.resolve(id + ".json");
            if (!Files.exists(f)) return new TreeMap<>();
            return mapper.readValue(f.toFile(), new TypeReference<TreeMap<String, String>>() {
            });
        });
    }
}
