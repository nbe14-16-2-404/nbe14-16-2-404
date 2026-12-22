package com.back.domain.play.datastore;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 방이 열릴 때 {@link #open}, 닫힐 때 {@link #close}를 한 번씩 부른다.
 * <p>
 * 같은 게임의 방이 여러 개면(예: 발행 직후 옛 버전 방 + 새 버전 방) 저장소 하나를 함께 쓴다.
 * 방마다 따로 읽어 두면 서로의 기록을 덮어쓰기 때문이다. 게임 서버가 한 대라는 전제이며, 여러 대가 되면 다시 설계해야 한다.
 */
@Service
@Slf4j
public class DataStoreService {
    private record StoreId(long gameAppId, DataStoreScope scope) {
    }

    private record Opened(DataStore store, int rooms) {
    }

    private final DataStoreEntryRepository repository;
    private final TransactionTemplate tx;
    private final Map<StoreId, Opened> opened = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public DataStoreService(DataStoreEntryRepository repository, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** DB에서 읽으므로 방 루프가 아니라 방을 만드는 쪽에서 부른다. */
    public DataStore open(long gameAppId, DataStoreScope scope) {
        return opened.compute(new StoreId(gameAppId, scope), (id, current) -> current == null
                ? new Opened(load(id), 1)
                : new Opened(current.store(), current.rooms() + 1)
        ).store();
    }

    /** 마지막 방이 닫히면 남은 변경을 저장하고 메모리에서 내린다. */
    public void close(long gameAppId, DataStoreScope scope) {
        opened.computeIfPresent(new StoreId(gameAppId, scope), (id, current) -> {
            if (current.rooms() > 1) return new Opened(current.store(), current.rooms() - 1);
            flushQuietly(id, current.store());
            return null;
        });
    }

    /** 재배포로 서버가 내려갈 때 남은 변경을 저장한다. */
    @PreDestroy
    void shutdown() {
        opened.forEach((id, current) -> flushQuietly(id, current.store()));
        executor.close();
    }

    private DataStore load(StoreId id) {
        Map<String, String> values = repository.findByGameAppIdAndScope(id.gameAppId(), id.scope()).stream()
                .collect(Collectors.toMap(DataStoreEntry::getKey, DataStoreEntry::getValueJson));
        return new DataStore(values, batch -> write(id, batch), task -> executor.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.warn("DataStore 저장 실패, 다음 저장 때 다시 시도합니다: {}", id, e);
            }
        }));
    }

    private void write(StoreId id, Map<String, String> batch) {
        tx.executeWithoutResult(status -> {
            Map<String, DataStoreEntry> existing = repository
                    .findByGameAppIdAndScopeAndKeyIn(id.gameAppId(), id.scope(), batch.keySet()).stream()
                    .collect(Collectors.toMap(DataStoreEntry::getKey, Function.identity()));
            batch.forEach((key, json) -> {
                DataStoreEntry entry = existing.get(key);
                if (entry != null) entry.modifyValueJson(json);
                else repository.save(new DataStoreEntry(id.gameAppId(), id.scope(), key, json));
            });
        });
    }

    private void flushQuietly(StoreId id, DataStore store) {
        try {
            store.flush();
        } catch (RuntimeException e) {
            log.error("DataStore 마지막 저장 실패: {}", id, e);
        }
    }
}
