package com.back.domain.game.game.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.exception.ServiceException;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor
public class Game extends BaseEntity {
    // 사용자 한 턴의 제한 시간. 이 시간 안에 단어를 내지 못하면 패배한다. (봇은 단어 제출 요청 안에서 바로 답하므로 제한이 없다)
    public static final Duration TURN_TIME_LIMIT = Duration.ofSeconds(20);

    // 단어 제출을 받을 때만 더 기다려 주는 여유 시간.
    // 사용자가 19.9초에 낸 단어가 네트워크를 타고 20초를 넘겨 도착할 수 있어서, 그만큼은 제시간에 낸 것으로 본다.
    public static final Duration SUBMIT_GRACE = Duration.ofSeconds(2);

    @ManyToOne(fetch = FetchType.LAZY)
    private Member member;        // 회원 대전이면 값 있음, 게스트면 null

    private String guestToken;    // 게스트 대전이면 값 있음, 회원이면 null

    @Enumerated(EnumType.STRING)
    private GameStatus status;

    @Enumerated(EnumType.STRING)
    private GameResult result;    // 끝나기 전에는 null

    @Enumerated(EnumType.STRING)
    private GameEndReason endReason; // 끝나기 전에는 null

    private LocalDateTime endedAt;   // 끝나기 전에는 null

    @Enumerated(EnumType.STRING)
    private GameDifficulty difficulty; // 난이도가 생기기 전에 만든 대전은 null

    // 이번 사용자 턴이 시작된 시각. 제한 시간은 여기서부터 잰다.
    // 대전 시작, 봇 턴 저장, 서버 오류로 제출이 취소됐을 때 다시 잡는다.
    // 마지막 턴 시각으로 계산하지 않고 따로 두는 이유: 서버 오류로 제출이 취소되면 턴이 저장되지 않아,
    // 턴 시각만으로는 사용자에게 시간을 새로 줄 방법이 없기 때문이다.
    private LocalDateTime turnStartedAt; // 이 칸이 생기기 전에 만든 대전은 null

    private Game(Member member, String guestToken, GameDifficulty difficulty) {
        this.member = member;
        this.guestToken = guestToken;
        this.status = GameStatus.IN_PROGRESS;
        this.difficulty = difficulty;
        // 첫 턴에도 제한 시간을 둔다. 대전만 시작해 두고 무한정 방치하지 못하게 하기 위함
        this.turnStartedAt = LocalDateTime.now();
    }

    public static Game ofMember(Member member) {
        return ofMember(member, GameDifficulty.HARD);
    }

    public static Game ofMember(Member member, GameDifficulty difficulty) {
        return new Game(member, null, difficulty);
    }

    public static Game ofGuest(String guestToken) {
        return ofGuest(guestToken, GameDifficulty.HARD);
    }

    public static Game ofGuest(String guestToken, GameDifficulty difficulty) {
        return new Game(null, guestToken, difficulty);
    }

    // 난이도가 생기기 전의 대전은 지금의 어려움과 똑같이 진행됐으므로 어려움으로 본다.
    public GameDifficulty getDifficulty() {
        return difficulty == null ? GameDifficulty.HARD : difficulty;
    }

    // 이 칸이 생기기 전에 만든 대전은 turnStartedAt이 null이라 대전 시작 시각부터 잰다.
    public LocalDateTime getTurnStartedAt() {
        return turnStartedAt == null ? getCreatedAt() : turnStartedAt;
    }

    // 이번 사용자 턴의 시간을 처음부터 다시 잰다.
    public void restartTurn() {
        this.turnStartedAt = LocalDateTime.now();
    }

    // 이번 턴의 남은 시간(밀리초). 시간이 지났으면 0, 끝난 대전이면 null
    // 화면은 이 값으로 타이머를 그린다. 마감 시각 대신 남은 시간을 주는 이유: 사용자 PC 시계가 틀려도 타이머가 맞게 하기 위함
    // 초가 아니라 밀리초로 주는 이유: 초로 올림하면 화면 마감이 서버보다 최대 1초 늦어져,
    // 화면에 시간이 남아 보일 때 낸 단어가 늦었다고(400-7) 거절될 수 있다. 밀리초면 차이가 응답 지연만큼만 남는다.
    public Long getRemainingMillis(LocalDateTime now) {
        if (isFinished()) return null;

        Duration remaining = Duration.between(now, getTurnStartedAt().plus(TURN_TIME_LIMIT));

        return Math.max(0, remaining.toMillis());
    }

    // 제한 시간이 지났는지. 시간 초과 패배(timeout API)를 판정할 때 쓴다.
    public boolean isTurnTimeOver(LocalDateTime now) {
        return !now.isBefore(getTurnStartedAt().plus(TURN_TIME_LIMIT));
    }

    // 단어 제출을 받기에 너무 늦었는지. 제한 시간에 여유 시간(SUBMIT_GRACE)을 더해 판정한다.
    public boolean isTooLateToSubmit(LocalDateTime now) {
        return now.isAfter(getTurnStartedAt().plus(TURN_TIME_LIMIT).plus(SUBMIT_GRACE));
    }

    public boolean isGuest() {
        return member == null;
    }

    public boolean isFinished() {
        return status == GameStatus.FINISHED;
    }

    // 대전을 끝낸다. 이미 끝난 대전이면 400-6
    public void finish(GameResult result, GameEndReason endReason) {
        if (isFinished()) {
            throw new ServiceException("400-6", "이미 끝난 대전입니다.");
        }

        Objects.requireNonNull(result, "result는 null일 수 없습니다.");
        Objects.requireNonNull(endReason, "endReason은 null일 수 없습니다.");

        this.status = GameStatus.FINISHED;
        this.result = result;
        this.endReason = endReason;
        this.endedAt = LocalDateTime.now();
    }
}
