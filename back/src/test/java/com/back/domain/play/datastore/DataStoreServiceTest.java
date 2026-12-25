package com.back.domain.play.datastore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.back.domain.play.datastore.DataStoreScope.DRAFT;
import static com.back.domain.play.datastore.DataStoreScope.LIVE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 저장이 다른 스레드·트랜잭션에서 일어나므로 @Transactional로 되돌리지 않고 직접 지운다.
@SpringBootTest
@ActiveProfiles("test")
class DataStoreServiceTest {
    static final long GAME = 777;

    @Autowired
    DataStoreService service;
    @Autowired
    DataStoreEntryRepository repository;
    @Autowired
    PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        repository.deleteAll();
    }

    @Test
    @DisplayName("방을 닫았다 다시 열어도 값이 남아 있다")
    void persists() {
        DataStore store = service.open(GAME, LIVE);
        for (int i = 0; i <= 100; i++) assertThat(store.set("hits", String.valueOf(i))).isNull();
        store.set("이름", "\"철수\"");
        service.close(GAME, LIVE);

        DataStore reopened = service.open(GAME, LIVE);
        assertThat(reopened).isNotSameAs(store);
        assertThat(reopened.get("hits")).isEqualTo("100");
        assertThat(reopened.get("이름")).isEqualTo("\"철수\"");
        service.close(GAME, LIVE);
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("지운 값은 다시 열어도 돌아오지 않는다. 지운 뒤 다시 저장하면 새 값이 남는다")
    void removes() {
        DataStore store = service.open(GAME, LIVE);
        for (String key : List.of("지움", "다시 저장", "그대로")) store.set(key, "1");
        service.close(GAME, LIVE);

        store = service.open(GAME, LIVE);
        store.remove("지움");
        store.remove("다시 저장");
        store.set("다시 저장", "2");
        store.set("저장 전에 지움", "1");
        store.remove("저장 전에 지움");
        store.remove("없는 키");
        service.close(GAME, LIVE);

        DataStore reopened = service.open(GAME, LIVE);
        assertThat(reopened.get("지움")).isNull();
        assertThat(reopened.get("다시 저장")).isEqualTo("2");
        assertThat(reopened.get("그대로")).isEqualTo("1");
        service.close(GAME, LIVE);
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("테스트 플레이와 공개 게임의 저장소는 서로 다르다")
    void draftIsSeparate() {
        service.open(GAME, DRAFT).set("k", "1");
        assertThat(service.open(GAME, LIVE).get("k")).isNull();
        service.close(GAME, DRAFT);
        service.close(GAME, LIVE);
    }

    @Test
    @DisplayName("같은 게임의 방 두 개는 저장소를 함께 쓴다")
    void sharedBetweenRooms() {
        DataStore a = service.open(GAME, LIVE);
        DataStore b = service.open(GAME, LIVE);
        a.set("k", "1");
        assertThat(b.get("k")).isEqualTo("1");
        service.close(GAME, LIVE);
        assertThat(service.open(GAME, LIVE)).isSameAs(b);
        service.close(GAME, LIVE);
        service.close(GAME, LIVE);
    }

    @Test
    @DisplayName("방을 닫을 때 저장에 실패해도, 다시 열면 값이 있고 다음에 닫을 때 저장한다")
    void keepsUnsavedValuesWhenCloseFails() {
        AtomicBoolean down = new AtomicBoolean(true);
        DataStoreService service = serviceWithTx(() -> {
            if (down.get()) throw new IllegalStateException("DB 끊김");
        });
        service.open(GAME, LIVE).set("k", "1");
        service.close(GAME, LIVE);
        assertThat(repository.count()).isZero();

        down.set(false);
        assertThat(service.open(GAME, LIVE).get("k")).isEqualTo("1");
        service.close(GAME, LIVE);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("닫으면서 저장하는 동안 DB가 느려도 다른 방을 여는 쪽은 기다리지 않는다")
    void openDoesNotWaitForClosingFlush() throws Exception {
        CountDownLatch saving = new CountDownLatch(1);
        CountDownLatch dbBack = new CountDownLatch(1);
        DataStoreService service = serviceWithTx(() -> {
            saving.countDown();
            dbBack.await();
        });
        DataStore store = service.open(GAME, LIVE);
        store.set("k", "1");
        Thread closing = Thread.ofVirtual().start(() -> service.close(GAME, LIVE));
        saving.await();
        while (closing.getState() == Thread.State.RUNNABLE || closing.getState() == Thread.State.NEW) Thread.sleep(5);

        try {
            assertThat(CompletableFuture.supplyAsync(() -> service.open(GAME, LIVE)).get(3, TimeUnit.SECONDS)).isSameAs(store);
        } finally {
            dbBack.countDown();
        }
        closing.join();
        service.close(GAME, LIVE);
        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("마지막 저장에 실패한 게임도 저장값을 지울 수 있고, 남아 있던 값이 나중에 다시 저장되지 않는다")
    void deletesAfterCloseFails() {
        AtomicBoolean down = new AtomicBoolean(false);
        DataStoreService service = serviceWithTx(() -> {
            if (down.get()) throw new IllegalStateException("DB 끊김");
        });
        service.open(GAME, DRAFT).set("저장됨", "1");
        service.close(GAME, DRAFT);
        assertThat(repository.count()).isEqualTo(1);

        down.set(true);
        service.open(GAME, DRAFT).set("저장 안 됨", "1");
        assertThat(deleteAll(service)).isFalse(); // 아직 열려 있다
        service.close(GAME, DRAFT);
        down.set(false);

        assertThat(deleteAll(service)).isTrue();
        service.shutdown(); // 메모리에 남은 값이 있으면 여기서 저장된다
        assertThat(repository.count()).isZero();
    }

    @Test
    @DisplayName("닫으면서 저장하는 중에 지우면, 저장이 끝나길 기다렸다가 그 값까지 지운다")
    void deleteWaitsForClosingFlush() throws Exception {
        CountDownLatch saving = new CountDownLatch(1);
        CountDownLatch dbBack = new CountDownLatch(1);
        DataStoreService service = serviceWithTx(() -> {
            saving.countDown();
            dbBack.await();
        });
        service.open(GAME, DRAFT).set("k", "1");
        CompletableFuture<Void> closing = CompletableFuture.runAsync(() -> service.close(GAME, DRAFT));
        saving.await();

        CompletableFuture<Boolean> deleting;
        try {
            // 방이 닫히기 전이면 false라, 닫는 중이 될 때까지 다시 부른다
            deleting = CompletableFuture.supplyAsync(() -> {
                while (!deleteAll(service)) Thread.onSpinWait();
                return true;
            });
            assertThatThrownBy(() -> deleting.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
        } finally {
            dbBack.countDown();
        }

        assertThat(deleting.get(5, TimeUnit.SECONDS)).isTrue();
        closing.get(5, TimeUnit.SECONDS);
        assertThat(repository.count()).isZero();
    }

    private boolean deleteAll(DataStoreService service) {
        return new TransactionTemplate(transactionManager).execute(status -> service.deleteAll(GAME));
    }

    /** DB 저장을 시작할 때마다 beforeSave를 먼저 부르는 서비스 */
    private DataStoreService serviceWithTx(Step beforeSave) {
        return new DataStoreService(repository, new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                try {
                    beforeSave.run();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return transactionManager.getTransaction(definition);
            }

            @Override
            public void commit(TransactionStatus status) {
                transactionManager.commit(status);
            }

            @Override
            public void rollback(TransactionStatus status) {
                transactionManager.rollback(status);
            }
        });
    }

    private interface Step {
        void run() throws Exception;
    }

    @Test
    @DisplayName("방이 열려 있을 때 비우면 그 방에서도 사라지고 옛 값이 다시 저장되지 않는다. 다른 구분의 값은 그대로다")
    void clearsWhileOpen() {
        service.open(GAME, LIVE).set("live", "1");
        service.close(GAME, LIVE);
        DataStore store = service.open(GAME, DRAFT);
        store.set("old", "1");
        assertThat(service.findAll(GAME, DRAFT)).isEqualTo(Map.of("old", "1")); // 아직 DB에 쓰기 전이어도 보인다

        service.clear(GAME, DRAFT);
        assertThat(store.get("old")).isNull();
        store.set("new", "2"); // 비운 뒤 저장한 값은 남는다
        service.close(GAME, DRAFT);

        assertThat(service.findAll(GAME, DRAFT)).isEqualTo(Map.of("new", "2"));
        assertThat(service.findAll(GAME, LIVE)).isEqualTo(Map.of("live", "1"));

        service.clear(GAME, DRAFT); // 닫혀 있을 때
        assertThat(service.findAll(GAME, DRAFT)).isEmpty();
    }

    @Test
    @DisplayName("DB에 저장하는 중에 비우면, 저장이 끝나길 기다렸다가 그 값까지 지운다")
    void clearWaitsForWrite() throws Exception {
        CountDownLatch saving = new CountDownLatch(1);
        CountDownLatch dbBack = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        DataStoreService service = serviceWithTx(() -> {
            if (!first.getAndSet(false)) return; // 지우는 쪽은 붙잡지 않는다
            saving.countDown();
            dbBack.await();
        });
        service.open(GAME, DRAFT).set("k", "1");
        saving.await();

        CompletableFuture<Void> clearing;
        try {
            clearing = CompletableFuture.runAsync(() -> service.clear(GAME, DRAFT));
            assertThatThrownBy(() -> clearing.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
        } finally {
            dbBack.countDown();
        }

        clearing.get(5, TimeUnit.SECONDS);
        service.close(GAME, DRAFT);
        assertThat(repository.count()).isZero();
    }

    @Test
    @DisplayName("닫힌 저장소를 비우는 중에도 방은 기다리지 않고 열리고, 비운 뒤에는 그 방에 옛 값이 남지 않는다")
    void openWhileClearing() throws Exception {
        service.open(GAME, DRAFT).set("old", "1");
        service.close(GAME, DRAFT);
        CountDownLatch deleting = new CountDownLatch(1);
        CountDownLatch dbBack = new CountDownLatch(1);
        DataStoreService service = serviceWithTx(() -> {
            deleting.countDown();
            dbBack.await();
        });

        CompletableFuture<Void> clearing = CompletableFuture.runAsync(() -> service.clear(GAME, DRAFT));
        DataStore store;
        try {
            assertThat(deleting.await(5, TimeUnit.SECONDS)).isTrue();
            store = CompletableFuture.supplyAsync(() -> service.open(GAME, DRAFT)).get(5, TimeUnit.SECONDS);
        } finally {
            dbBack.countDown();
        }
        clearing.get(5, TimeUnit.SECONDS);

        assertThat(store.get("old")).isNull();
        store.set("new", "2");
        service.close(GAME, DRAFT);
        assertThat(service.findAll(GAME, DRAFT)).isEqualTo(Map.of("new", "2"));
    }

    @Test
    @DisplayName("DB에서 지우지 못하면 메모리의 값도 그대로 두고, 저장하지 않은 값을 잃지 않는다")
    void clearFailureKeepsValues() {
        List<Map<String, String>> written = new ArrayList<>();
        DataStore store = new DataStore(Map.of("a", "1"), written::add, task -> {
        });
        store.set("b", "2");

        assertThatThrownBy(() -> store.clear(() -> {
            throw new IllegalStateException("DB 끊김");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(store.entries()).isEqualTo(Map.of("a", "1", "b", "2"));
        store.flush();
        assertThat(written).containsExactly(Map.of("b", "2"));
    }

    @Test
    @DisplayName("한도를 넘으면 이유를 돌려주고 저장하지 않는다")
    void limits() {
        DataStore store = new DataStore(Map.of(), batch -> { }, Runnable::run);
        assertThat(store.set("", "1")).isNotNull();
        assertThat(store.set("k".repeat(101), "1")).isNotNull();
        assertThat(store.set("k", "x".repeat(4001))).isNotNull();
        for (int i = 0; i < DataStore.MAX_KEYS; i++) assertThat(store.set("k" + i, "1")).isNull();
        assertThat(store.set("하나 더", "1")).contains("한도");
        assertThat(store.set("k0", "2")).isNull();

        store.remove("k0");
        assertThat(store.set("하나 더", "1")).isNull();
    }

    @Test
    @DisplayName("저장하지 못하는 동안 저장하고 지우기를 되풀이해도 밀린 변경이 끝없이 쌓이지 않고, 저장되면 다시 쓸 수 있다")
    void limitsUnsaved() {
        List<Runnable> tasks = new ArrayList<>();
        boolean[] down = {true};
        DataStore[] opened = new DataStore[1];
        DataStore store = opened[0] = new DataStore(Map.of("coins", "1"), batch -> {
            if (!down[0]) return;
            assertThat(opened[0].set("쓰는 중에", "1")).contains("밀려"); // 실패하면 돌아올 것까지 센다
            throw new IllegalStateException("DB 끊김");
        }, tasks::add);
        for (int i = 0; i < DataStore.MAX_UNSAVED; i++) {
            assertThat(store.set("k" + i, "1")).isNull();
            store.remove("k" + i);
        }
        assertThatThrownBy(() -> tasks.removeFirst().run()).hasMessage("DB 끊김");
        assertThat(store.set("하나 더", "1")).contains("밀려");
        assertThat(store.set("coins", "2")).isNull(); // 이미 있는 키의 값은 고칠 수 있다

        down[0] = false;
        tasks.removeFirst().run(); // 거절하면서 다시 예약한 저장
        assertThat(store.set("하나 더", "1")).isNull();
    }

    @Test
    @DisplayName("저장하는 사이에 지운 값은, 그 저장이 실패해도 되살아나지 않는다")
    void removedWhileWriteFails() {
        List<Map<String, String>> written = new ArrayList<>();
        DataStore[] store = new DataStore[1];
        store[0] = new DataStore(Map.of(), batch -> {
            written.add(batch);
            if (written.size() > 1) return;
            store[0].remove("k");
            throw new IllegalStateException("DB 끊김");
        }, task -> { });

        store[0].set("k", "1");
        assertThatThrownBy(store[0]::flush).hasMessage("DB 끊김");
        store[0].flush();

        assertThat(written.getLast()).containsOnlyKeys("k").containsEntry("k", null);
    }

    @Test
    @DisplayName("DB 저장이 실패한 값은 다음 저장 때 다시 쓴다")
    void retriesFailedWrite() {
        Map<String, String> db = new HashMap<>();
        boolean[] down = {true};
        List<Runnable> tasks = new ArrayList<>();
        DataStore store = new DataStore(Map.of(), batch -> {
            if (down[0]) throw new IllegalStateException("DB 끊김");
            db.putAll(batch);
        }, tasks::add);

        store.set("a", "1");
        assertThatThrownBy(() -> tasks.removeFirst().run()).hasMessage("DB 끊김");
        down[0] = false;
        store.set("b", "2");
        tasks.removeFirst().run();

        assertThat(db).containsOnly(Map.entry("a", "1"), Map.entry("b", "2"));
    }
}
