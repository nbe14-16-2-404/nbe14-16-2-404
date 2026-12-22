package com.back.domain.play.datastore;

import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import static lombok.AccessLevel.PROTECTED;

/** 스크립트의 datastore.set(key, value)로 저장한 값 하나. */
@Entity
@Table(
        name = "datastore_entry",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_datastore_entry_game_app_scope_key",
                columnNames = {"game_app_id", "scope", "store_key"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class DataStoreEntry extends BaseEntity {
    @Column(nullable = false)
    private long gameAppId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DataStoreScope scope;

    // key는 SQL 예약어라 컬럼 이름을 store_key로 둔다
    @Column(name = "store_key", nullable = false, length = DataStore.MAX_KEY_CHARS)
    private String key;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(nullable = false)
    private String valueJson;

    public DataStoreEntry(long gameAppId, DataStoreScope scope, String key, String valueJson) {
        this.gameAppId = gameAppId;
        this.scope = scope;
        this.key = key;
        this.valueJson = valueJson;
    }

    public void modifyValueJson(String valueJson) {
        this.valueJson = valueJson;
    }
}
