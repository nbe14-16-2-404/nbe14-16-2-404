package com.back.domain.game.gameTurn.dto;

import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.word.word.dto.WordDto;

// Notion 명세의 GameTurnDto 기준 (turnNumber, playerType, word)
public record GameTurnDto(
        int turnNumber,
        PlayerType playerType,
        WordDto word
) {
    public GameTurnDto(GameTurn gameTurn) {
        this(
                gameTurn.getTurnNumber(),
                gameTurn.getPlayerType(),
                new WordDto(gameTurn.getWord())
        );
    }
}
