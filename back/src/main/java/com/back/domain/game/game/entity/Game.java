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

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor
public class Game extends BaseEntity {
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

    private Game(Member member, String guestToken, GameDifficulty difficulty) {
        this.member = member;
        this.guestToken = guestToken;
        this.status = GameStatus.IN_PROGRESS;
        this.difficulty = difficulty;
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
