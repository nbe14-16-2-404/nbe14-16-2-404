package com.back.domain.play.game.dto;

import com.back.domain.play.game.place.Place;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 에디터가 쓰는 초안. 주인에게만 준다.
 */
public record GameDraftDto(
        GameAppDto game,
        Place place,
        @Schema(description = "스크립트의 http.fetch가 부를 수 있는 도메인") List<String> allowedHosts,
        @Schema(description = "초안을 마지막으로 저장한 시각") LocalDateTime savedAt,
        @Schema(description = "스크립트 문법 오류. 없으면 null") String scriptError
) {
}
