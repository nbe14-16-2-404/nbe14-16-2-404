package com.back.domain.play.game.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 발행한 버전 목록의 한 줄. 맵과 스크립트는 넣지 않는다.
 *
 * @param title       발행할 때의 게임 이름
 * @param publishedAt 발행한 시각. 서버와 화면의 시간대가 달라도 맞게 보이도록 시간대를 붙인다
 */
public record GameVersionDto(int version, String title, OffsetDateTime publishedAt) {
    public GameVersionDto(int version, String title, LocalDateTime savedAt) {
        this(version, title, savedAt.atZone(ZoneId.systemDefault()).toOffsetDateTime());
    }
}
