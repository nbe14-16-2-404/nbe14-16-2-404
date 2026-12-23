package com.back.domain.play.datastore;

/**
 * 테스트 플레이에서 저장한 값 하나.
 *
 * @param valueJson 스크립트가 저장한 값의 JSON. 예: 3, "철수", {"stage":2}. 길면 앞부분만 담는다
 * @param length    자르기 전 valueJson의 글자 수. valueJson보다 길면 잘린 것이다
 */
public record DraftDataDto(String key, String valueJson, int length) {
    /** 값은 1,000개까지, 하나가 4,000자까지 될 수 있다. 다 보내면 에디터를 열 때마다 10MB 넘게 받을 수 있다 */
    static final int MAX_SHOWN_CHARS = 200;

    static DraftDataDto of(String key, String valueJson) {
        return new DraftDataDto(key, cut(valueJson), valueJson.length());
    }

    private static String cut(String text) {
        if (text.length() <= MAX_SHOWN_CHARS) return text;
        // 이모지처럼 두 칸을 쓰는 글자의 가운데를 자르지 않는다
        int end = Character.isHighSurrogate(text.charAt(MAX_SHOWN_CHARS - 1)) ? MAX_SHOWN_CHARS - 1 : MAX_SHOWN_CHARS;
        return text.substring(0, end);
    }
}
