package com.back.domain.play.datastore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    @DisplayName("한도를 넘으면 이유를 돌려주고 저장하지 않는다")
    void limits() {
        DataStore store = new DataStore(Map.of(), batch -> { }, Runnable::run);
        assertThat(store.set("", "1")).isNotNull();
        assertThat(store.set("k".repeat(101), "1")).isNotNull();
        assertThat(store.set("k", "x".repeat(4001))).isNotNull();
        for (int i = 0; i < DataStore.MAX_KEYS; i++) assertThat(store.set("k" + i, "1")).isNull();
        assertThat(store.set("하나 더", "1")).contains("한도");
        assertThat(store.set("k0", "2")).isNull();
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
