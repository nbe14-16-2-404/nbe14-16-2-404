package com.back.domain.play.scripterror;

import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import static lombok.AccessLevel.PROTECTED;

/** 공개 방에서 난 스크립트 오류. 같은 버전에서 난 같은 내용의 오류는 한 줄로 묶어 횟수만 센다. */
@Entity
@Table(name = "script_error", indexes = @Index(name = "idx_script_error_game_app", columnList = "game_app_id"))
@Getter
@NoArgsConstructor(access = PROTECTED)
public class ScriptError extends BaseEntity {
    public static final int MAX_MESSAGE_CHARS = 500;

    @Column(nullable = false)
    private long gameAppId;

    /** 오류가 난 발행 버전. 줄 번호는 이 버전의 스크립트 기준이다 */
    @Column(nullable = false)
    private int gameVersion;

    @Column(nullable = false, length = MAX_MESSAGE_CHARS)
    private String message;

    @Column(nullable = false)
    private long occurrences;

    @Column(nullable = false)
    private LocalDateTime lastAt;

    public ScriptError(long gameAppId, int gameVersion, String message) {
        this.gameAppId = gameAppId;
        this.gameVersion = gameVersion;
        this.message = message;
    }

    /**
     * 횟수를 더하고, 마지막 시각은 지금 값과 넘긴 값 중 늦은 쪽을 남긴다.
     * 같은 위치의 여러 오류를 한 줄로 묶을 때는 시각순이 아니라 처음 기록된 순서로 더하므로, 그대로 덮어쓰면 더 이른 시각이 남는다.
     */
    public void addOccurrences(long more, LocalDateTime lastAt) {
        this.occurrences += more;
        if (this.lastAt == null || lastAt.isAfter(this.lastAt)) this.lastAt = lastAt;
    }
}
