package com.back.domain.play.report;

import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import static lombok.AccessLevel.PROTECTED;

/**
 * 한 회원이 한 게임을 신고한 내용. 다시 신고하면 같은 줄을 고친다.
 * 처리되지 않은 신고의 modifiedAt은 마지막으로 내용이 바뀐 시각이다. 똑같은 내용으로 다시 신고하거나 처리할 때는 바뀌지 않는다.
 */
@Entity
@Table(
        name = "game_report",
        // 같은 회원의 신고는 한 줄만 남게 한다. 게임별로 찾을 때의 인덱스로도 쓴다
        uniqueConstraints = @UniqueConstraint(name = "uk_game_report_game_app_member", columnNames = {"game_app_id", "member_id"})
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class GameReport extends BaseEntity {
    public static final int MAX_DETAIL_CHARS = 500;

    @Column(nullable = false)
    private long gameAppId;

    /** 신고한 회원. 운영자에게만 보여 준다 */
    @Column(nullable = false)
    private long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GameReportReason reason;

    /** 자세한 내용. 적지 않았으면 빈 글자 */
    @Column(nullable = false, length = MAX_DETAIL_CHARS)
    private String detail;

    /** 운영자가 처리한 때. 아직이면 null */
    private LocalDateTime resolvedAt;

    public GameReport(long gameAppId, long memberId, GameReportReason reason, String detail) {
        this.gameAppId = gameAppId;
        this.memberId = memberId;
        this.reason = reason;
        this.detail = detail;
    }

    /** 다시 신고한다. 이미 처리된 신고면 처리되지 않은 것으로 돌아온다. */
    public void reportAgain(GameReportReason reason, String detail) {
        this.reason = reason;
        this.detail = detail;
        this.resolvedAt = null;
    }
}
