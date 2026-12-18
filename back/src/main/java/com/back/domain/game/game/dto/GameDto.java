package com.back.domain.game.game.dto;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;

import java.time.LocalDateTime;

public class GameDto {
    public final long id;
    public final GameStatus status;
    public final GameResult result;
    public final GameEndReason endReason;
    public final boolean guest;
    public final LocalDateTime createdAt;
    public final LocalDateTime endedAt;

    public GameDto(Game game) {
        this.id = game.getId();
        this.status = game.getStatus();
        this.result = game.getResult();
        this.endReason = game.getEndReason();
        this.guest = game.isGuest();
        this.createdAt = game.getCreatedAt();
        this.endedAt = game.getEndedAt();
    }
}
