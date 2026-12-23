package com.back.standard.util;

/**
 * 초성 추출. (사과 → ㅅㄱ)
 * <p>
 * 완성된 한글 음절만 초성으로 바꾸고, 그 밖의 글자(공백, 영문, 숫자, ㄱ 같은 낱자)는 그대로 둔다.
 */
public final class Chosung {
    private static final char HANGUL_START = '가';
    private static final char HANGUL_END = '힣';
    private static final int SYLLABLES_PER_CHO = 21 * 28; // 중성 21개 × 종성 28개(받침 없음 포함)
    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";

    private Chosung() {
    }

    public static String extract(String word) {
        StringBuilder result = new StringBuilder(word.length());
        for (char c : word.toCharArray()) {
            boolean isSyllable = c >= HANGUL_START && c <= HANGUL_END;
            result.append(isSyllable ? CHO.charAt((c - HANGUL_START) / SYLLABLES_PER_CHO) : c);
        }
        return result.toString();
    }
}
