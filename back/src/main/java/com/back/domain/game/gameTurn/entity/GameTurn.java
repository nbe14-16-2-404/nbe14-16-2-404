package com.back.domain.game.gameTurn.entity;

import com.back.domain.game.game.entity.Game;
import com.back.domain.word.word.entity.Word;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * 대전의 턴 하나 (사용자 또는 봇이 낸 단어 하나)
 */
@Entity
@Table(uniqueConstraints = {
        // 한 대전에서 같은 단어는 한 번만 쓸 수 있다 (중복 단어 규칙 400-3의 최종 방어선).
        @UniqueConstraint(name = GameTurn.UK_GAME_WORD, columnNames = {"game_id", "word_id"}),
        // 동시 요청으로 같은 턴 번호가 두 번 저장되면 마지막 턴(앞 글자 규칙)이 틀어지므로 막는다.
        @UniqueConstraint(name = "uk_game_turn_game_turn_number", columnNames = {"game_id", "turn_number"})
})
@Getter
@NoArgsConstructor
public class GameTurn extends BaseEntity {
    // (game_id, word_id) 유니크 제약의 이름. 제약 위반을 400-3으로 바꿀 때(GameTurnService) 이 이름으로 알아본다.
    public static final String UK_GAME_WORD = "uk_game_turn_game_word";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    private Game game;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    private Word word;

    // 1부터 시작한다.
    @Column(nullable = false)
    private int turnNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PlayerType playerType;

    public GameTurn(Game game, Word word, int turnNumber, PlayerType playerType) {
        // 여기서 막지 않으면 flush할 때에야 NOT NULL 제약에서 예외가 나서 원인을 찾기 어렵다.
        Objects.requireNonNull(game, "game은 null일 수 없습니다.");
        Objects.requireNonNull(word, "word는 null일 수 없습니다.");
        Objects.requireNonNull(playerType, "playerType은 null일 수 없습니다.");

        if (turnNumber < 1) {
            throw new IllegalArgumentException("turnNumber는 1 이상이어야 합니다.");
        }

        this.game = game;
        this.word = word;
        this.turnNumber = turnNumber;
        this.playerType = playerType;
    }
}
