package com.back.domain.play.game.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static jakarta.persistence.FetchType.LAZY;
import static jakarta.persistence.GenerationType.IDENTITY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 게임의 제목·설명·허용 도메인 + 맵 + 스크립트 한 벌. version 0은 편집 중인 초안이고, 1부터는 발행본이다.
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

    @Column(nullable = false, length = 40)
    private String title;

    @Column(nullable = false, length = 500)
    private String description;

    /** 스크립트가 http.fetch로 부를 수 있는 도메인. 비어 있으면 외부 호출 불가 */
    @ElementCollection
    @CollectionTable(name = "game_allowed_host", joinColumns = @JoinColumn(name = "game_version_id"))
    @Column(name = "host", nullable = false)
    private List<String> allowedHosts = new ArrayList<>();

    @Column(nullable = false, length = 2)
    private String dimension;

    /** 맵의 배경색(#rrggbb). 배경색 기능이 생기기 전에 저장한 게임은 null */
    @Column(length = 7)
    private String skyColor;

    // LONG32VARCHAR: PostgreSQL에서 text로 만들어진다. (@Lob을 쓰면 oid라는 별도 저장소로 가서 다루기 어렵다)
    /** 블록 목록(JSON 배열) */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(nullable = false)
    private String placeJson;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(nullable = false)
    private String script;

    /** 스크립트 모듈 목록(JSON 배열). 모듈 기능이 생기기 전에 저장한 게임은 null */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    private String modulesJson;

    @Column(nullable = false)
    private LocalDateTime savedAt;

    public GameVersion(GameApp gameApp, int version, String title, String description, List<String> allowedHosts,
                       String dimension, String skyColor, String placeJson, String script,
                       String modulesJson) {
        this.gameApp = gameApp;
        this.version = version;
        write(title, description, allowedHosts, dimension, skyColor, placeJson, script, modulesJson);
    }

    public void overwriteDraft(String title, String description, List<String> allowedHosts,
                               String dimension, String skyColor, String placeJson, String script,
                               String modulesJson) {
        if (version != DRAFT) throw new IllegalStateException("발행본은 바꿀 수 없습니다.");
        write(title, description, allowedHosts, dimension, skyColor, placeJson, script, modulesJson);
    }

    /** 초안을 그대로 복사해 발행본을 만든다. */
    public GameVersion copyAs(int newVersion) {
        return new GameVersion(gameApp, newVersion, title, description, allowedHosts, dimension, skyColor, placeJson,
                script, modulesJson);
    }

    private void write(String title, String description, List<String> allowedHosts,
                       String dimension, String skyColor, String placeJson, String script,
                       String modulesJson) {
        this.title = title;
        this.description = description;
        this.allowedHosts.clear();
        this.allowedHosts.addAll(allowedHosts);
        this.dimension = dimension;
        this.skyColor = skyColor;
        this.placeJson = placeJson;
        this.script = script;
        this.modulesJson = modulesJson;
        // DB는 마이크로초까지만 저장한다. 자르지 않으면 저장 응답으로 준 시각과 DB의 시각이 달라, 자기 저장과 겹쳤다고 잘못 거절한다
        this.savedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }
}
