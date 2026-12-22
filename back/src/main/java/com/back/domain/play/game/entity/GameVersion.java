package com.back.domain.play.game.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

import static jakarta.persistence.FetchType.LAZY;
import static jakarta.persistence.GenerationType.IDENTITY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 게임의 맵 + 스크립트 한 벌. version 0은 편집 중인 초안이고, 1부터는 발행본이다.
 * 초안은 저장할 때마다 덮어쓰고, 발행본은 한 번 만들면 바꾸지 않는다.
 */
@Entity
@Table(
        name = "game_version",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_game_version_game_app_version",
                columnNames = {"game_app_id", "version"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class GameVersion {
    public static final int DRAFT = 0;

    @Id
    @GeneratedValue(strategy = IDENTITY)
    private long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "game_app_id")
    private GameApp gameApp;

    @Column(nullable = false)
    private int version;

    @Column(nullable = false, length = 2)
    private String dimension;

    // LONG32VARCHAR: PostgreSQL에서 text로 만들어진다. (@Lob을 쓰면 oid라는 별도 저장소로 가서 다루기 어렵다)
    /** 블록 목록(JSON 배열) */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(nullable = false)
    private String placeJson;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(nullable = false)
    private String script;

    @Column(nullable = false)
    private LocalDateTime savedAt;

    public GameVersion(GameApp gameApp, int version, String dimension, String placeJson, String script) {
        this.gameApp = gameApp;
        this.version = version;
        write(dimension, placeJson, script);
    }

    public void overwriteDraft(String dimension, String placeJson, String script) {
        if (version != DRAFT) throw new IllegalStateException("발행본은 바꿀 수 없습니다.");
        write(dimension, placeJson, script);
    }

    /** 초안을 그대로 복사해 발행본을 만든다. */
    public GameVersion copyAs(int newVersion) {
        return new GameVersion(gameApp, newVersion, dimension, placeJson, script);
    }

    private void write(String dimension, String placeJson, String script) {
        this.dimension = dimension;
        this.placeJson = placeJson;
        this.script = script;
        this.savedAt = LocalDateTime.now();
    }
}
