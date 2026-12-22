package com.demo.blox.game;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 게임을 data/games/{id}.json 파일로 저장한다.
 *
 * <p>데모라서 DB 대신 파일을 쓴다. 실제 서비스라면 게임 메타데이터는 DB, Place 파일은 오브젝트 스토리지(S3 등)에 둔다.
 * 실행할 때 아직 없는 샘플 게임(resources/samples)을 넣어 둔다.
 */
@Component
public class GameStore {

    private static final List<String> SAMPLES = List.of("samples/fade-obby.json", "samples/coin-jump-2d.json", "samples/word-chain.json");

    private final ObjectMapper mapper;
    private final Path dir;
    private final Map<Long, GameRecord> cache = new ConcurrentHashMap<>();

    public GameStore(ObjectMapper mapper, @Value("${blox.data-dir}") String dataDir) {
        this.mapper = mapper;
        this.dir = Path.of(dataDir, "games");
        load();
        seedSamples();
    }

    public List<GameRecord> list() {
        List<GameRecord> out = new ArrayList<>(cache.values());
        out.sort(Comparator.comparingLong((GameRecord g) -> g.updatedAt).reversed());
        return out;
    }

    public Optional<GameRecord> find(long id) {
        return Optional.ofNullable(cache.get(id));
    }

    public synchronized GameRecord create(String title, String description, Place place) {
        GameRecord g = new GameRecord();
        g.id = cache.keySet().stream().mapToLong(Long::longValue).max().orElse(0) + 1;
        g.title = title;
        g.description = description == null ? "" : description;
        place.normalize();
        g.draft = place;
        g.createdAt = g.updatedAt = System.currentTimeMillis();
        save(g);
        return g;
    }

    public synchronized void save(GameRecord g) {
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(g.id + ".json.tmp");
            mapper.writerWithDefaultPrettyPrinter().writeValue(tmp.toFile(), g);
            Files.move(tmp, dir.resolve(g.id + ".json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            cache.put(g.id, g);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized void delete(long id) {
        try {
            Files.deleteIfExists(dir.resolve(id + ".json"));
            cache.remove(id);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void load() {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                GameRecord g = mapper.readValue(f.toFile(), GameRecord.class);
                cache.put(g.id, g);
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 같은 제목의 게임이 아직 없는 샘플만 넣는다. 바로 플레이할 수 있게 draft 와 published 를 같게 넣는다. */
    private void seedSamples() {
        for (String path : SAMPLES) {
            try (InputStream in = new ClassPathResource(path).getInputStream()) {
                Sample s = mapper.readValue(in, Sample.class);
                if (cache.values().stream().anyMatch(g -> g.title.equals(s.title))) continue;
                if (s.scriptFile != null) {
                    // 긴 스크립트는 읽기 쉽게 별도 .js 파일로 둔다
                    try (InputStream js = new ClassPathResource("samples/" + s.scriptFile).getInputStream()) {
                        s.place.script = new String(js.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    }
                }
                GameRecord g = create(s.title, s.description, s.place);
                if (s.allowedHosts != null) g.allowedHosts = new java.util.ArrayList<>(s.allowedHosts);
                g.published = g.draft.copy();
                g.version = 1;
                g.publishedAt = System.currentTimeMillis();
                save(g);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    record Sample(String title, String description, Place place, List<String> allowedHosts, String scriptFile) {
    }
}
