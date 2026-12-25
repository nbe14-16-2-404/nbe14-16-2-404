package com.back.domain.play.playcount;

import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import static lombok.AccessLevel.PROTECTED;

/** 한 회원이 한 게임을 플레이한 횟수. 회원마다 한 줄이라, 줄 수가 곧 플레이한 사람 수다. */
@Entity
@Table(
        name = "game_play",
        // 같은 회원이 동시에 처음 들어와도 한 줄만 남게 한다. 게임별로 합칠 때의 인덱스로도 쓴다
        uniqueConstraints = @UniqueConstraint(name = "uk_game_play_game_app_member", columnNames = {"game_app_id", "member_id"}),
        // 회원이 최근에 플레이한 게임을 찾을 때 쓴다
        indexes = @Index(name = "idx_game_play_member", columnList = "member_id")
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class GamePlay extends BaseEntity {
    @Column(nullable = false)
    private long gameAppId;

    @Column(nullable = false)
    private long memberId;

    @Column(nullable = false)
    private long playCount;

    /** 마지막으로 방에 있던 시각. 들어올 때와 나갈 때 바꾼다. 횟수에 넣지 않은 재입장도 포함한다 */
    @Column(nullable = false)
    private LocalDateTime lastPlayedAt;

    public GamePlay(long gameAppId, long memberId, LocalDateTime playedAt) {
        this.gameAppId = gameAppId;
        this.memberId = memberId;
        this.playCount = 1;
        this.lastPlayedAt = playedAt;
    }
}
