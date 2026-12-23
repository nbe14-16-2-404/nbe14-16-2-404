package com.back.domain.play.datastore;

/**
 * 테스트 플레이에서 저장한 값 하나.
 *
 * @param valueJson 스크립트가 저장한 값의 JSON. 예: 3, "철수", {"stage":2}
 */
public record DraftDataDto(String key, String valueJson) {
}
