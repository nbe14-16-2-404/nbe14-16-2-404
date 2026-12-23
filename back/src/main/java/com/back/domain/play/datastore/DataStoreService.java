package com.back.domain.play.datastore;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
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

    /**
     * 마지막 방이 닫히면 남은 변경을 저장하고 메모리에서 내린다.
     * 저장에 실패하면 내리지 않고 남겨 둔다. 그 게임이 다시 열리면 그대로 이어 쓰고, 다음에 닫히거나 서버가 내려갈 때 다시 저장한다.
     */
    public void close(long gameAppId, DataStoreScope scope) {
        StoreId id = new StoreId(gameAppId, scope);
        Opened left = opened.computeIfPresent(id, (key, current) ->
                new Opened(current.store(), Math.max(0, current.rooms() - 1)));
        if (left == null || left.rooms() > 0) return;

        // compute 안에서 저장하면 DB가 느릴 때 다른 게임의 open/close까지 막힌다.
        flushQuietly(id, left.store());
        // 저장하는 사이 방이 다시 열렸으면(rooms > 0) 내리지 않는다.
        opened.computeIfPresent(id, (key, current) ->
                current.rooms() == 0 && current.store().isSaved() ? null : current);
    }

    /**
     * 게임을 지울 때 저장값을 모두 지운다. 마지막 저장에 실패해 메모리에만 남은 값도 버린다.
     *
     * @return 열린 방이 있으면 지우지 않고 false
     */
    @Transactional
    public boolean deleteAll(long gameAppId) {
        for (DataStoreScope scope : DataStoreScope.values()) {
            StoreId id = new StoreId(gameAppId, scope);
            Opened current = opened.get(id);
            if (current == null) continue;
            // 확인한 뒤 방이 열렸을 수 있어, 내리는 순간에 열린 방이 없는지 다시 본다.
            if (opened.computeIfPresent(id, (key, latest) -> latest.rooms() == 0 ? null : latest) != null) return false;
            // 닫으면서 저장하는 중일 수 있다. 끝나길 기다린 뒤 지워야 지운 값이 다시 저장되지 않는다.
            current.store().discardUnsaved();
        }
        repository.deleteAllByGameAppId(gameAppId);
        return true;
    }

    /** 저장된 모든 값. 방이 열려 있으면 아직 DB에 쓰지 않은 값까지 보인다. */
    public Map<String, String> findAll(long gameAppId, DataStoreScope scope) {
        StoreId id = new StoreId(gameAppId, scope);
        Opened current = opened.get(id);
        return current != null ? current.store().entries() : readSaved(id);
    }

    /**
     * 저장값을 모두 비운다. 방이 열려 있으면 그 방이 쓰는 저장소도 함께 비운다.
     * 커밋까지 마친 뒤 방이 열려야 옛 값을 읽지 않으므로, 트랜잭션 안에서 부르지 않는다.
     */
    public void clear(long gameAppId, DataStoreScope scope) {
        Runnable deleteSaved = () -> tx.executeWithoutResult(status ->
                repository.deleteAllByGameAppIdAndScope(gameAppId, scope));
        // 지우는 동안 같은 저장소가 열리거나 닫히지 않게 compute 안에서 한다. 사람이 버튼을 누를 때만 하는 짧은 일이다.
        opened.compute(new StoreId(gameAppId, scope), (id, current) -> {
            if (current == null) {
                deleteSaved.run();
                return null;
            }
            current.store().clear(deleteSaved);
            return current;
        });
    }

    /** 재배포로 서버가 내려갈 때 남은 변경을 저장한다. */
    @PreDestroy
    void shutdown() {
        opened.forEach((id, current) -> flushQuietly(id, current.store()));
        executor.close();
    }

    private DataStore load(StoreId id) {
        return new DataStore(readSaved(id), batch -> write(id, batch), task -> executor.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.warn("DataStore 저장 실패, 다음 저장 때 다시 시도합니다: {}", id, e);
            }
        }));
    }

    private Map<String, String> readSaved(StoreId id) {
        return repository.findByGameAppIdAndScope(id.gameAppId(), id.scope()).stream()
                .collect(Collectors.toMap(DataStoreEntry::getKey, DataStoreEntry::getValueJson));
    }

    private void write(StoreId id, Map<String, String> batch) {
        tx.executeWithoutResult(status -> {
            Map<String, DataStoreEntry> existing = repository
                    .findByGameAppIdAndScopeAndKeyIn(id.gameAppId(), id.scope(), batch.keySet()).stream()
                    .collect(Collectors.toMap(DataStoreEntry::getKey, Function.identity()));
            List<DataStoreEntry> removed = new ArrayList<>();
            batch.forEach((key, json) -> {
                DataStoreEntry entry = existing.get(key);
                if (json == null) {
                    if (entry != null) removed.add(entry);
                } else if (entry != null) {
                    entry.modifyValueJson(json);
                } else {
                    repository.save(new DataStoreEntry(id.gameAppId(), id.scope(), key, json));
                }
            });
            repository.deleteAllByIdInBatch(removed.stream().map(DataStoreEntry::getId).toList());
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
