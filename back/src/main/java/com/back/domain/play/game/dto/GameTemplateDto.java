package com.back.domain.play.game.dto;

import com.back.domain.play.game.sample.GameSample;

/** @param name 게임을 만들 때 template으로 보내는 값 */
public record GameTemplateDto(String name, String title, String description, String dimension) {
    public GameTemplateDto(String name, GameSample sample) {
        this(name, sample.title(), sample.description(), sample.place().dimension);
    }
}
