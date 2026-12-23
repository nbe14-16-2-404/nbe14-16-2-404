package com.back.domain.play.game.dto;

import com.back.domain.play.game.sample.GameSample;
import io.swagger.v3.oas.annotations.media.Schema;

public record GameTemplateDto(
        @Schema(description = "게임을 만들 때 template으로 보내는 값") String name,
        String title,
        String description,
        @Schema(description = "2d 또는 3d") String dimension
) {
    public GameTemplateDto(String name, GameSample sample) {
        this(name, sample.title(), sample.description(), sample.place().dimension);
    }
}
