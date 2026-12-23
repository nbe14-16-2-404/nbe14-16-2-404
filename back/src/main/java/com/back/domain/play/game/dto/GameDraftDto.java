package com.back.domain.play.game.dto;

import com.back.domain.play.game.place.Place;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 에디터가 여는 게임 내용. 초안이거나, 예전에 발행한 버전이다. 주인에게만 준다.
 *
 * @param scriptError 스크립트 문법 오류. 없으면 null (오류가 있어도 저장은 된다)
 */
public record GameDraftDto(
        GameAppDto game,
        Place place,
        List<String> allowedHosts,
        LocalDateTime savedAt,
        String scriptError
) {
}
