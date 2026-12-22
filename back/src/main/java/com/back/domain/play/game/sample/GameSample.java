package com.back.domain.play.game.sample;

import com.back.domain.play.game.place.Place;

import java.util.List;

/** resources/play/samples 에 있는 샘플 게임 하나 */
public record GameSample(String title, String description, Place place, List<String> allowedHosts, String scriptFile) {
    public GameSample {
        if (allowedHosts == null) allowedHosts = List.of();
    }
}
