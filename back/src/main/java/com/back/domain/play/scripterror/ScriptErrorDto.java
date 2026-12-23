package com.back.domain.play.scripterror;

import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * @param version 오류가 난 발행 버전. 줄 번호는 이 버전의 스크립트 기준이다
 * @param count   같은 오류가 난 횟수
 * @param lastAt  마지막으로 난 시각. 서버와 화면의 시간대가 달라도 맞게 보이도록 시간대를 붙인다
 */
public record ScriptErrorDto(long id, int version, String message, long count, OffsetDateTime lastAt) {
    public ScriptErrorDto(ScriptError error) {
        this(error.getId(), error.getGameVersion(), error.getMessage(), error.getOccurrences(),
                error.getLastAt().atZone(ZoneId.systemDefault()).toOffsetDateTime());
    }
}
