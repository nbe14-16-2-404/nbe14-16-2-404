package com.back.standard.util;

import java.util.List;
import java.util.Set;

/**
 * 끝말잇기용 두음법칙. 앞 단어의 끝 글자로 다음 단어가 시작할 수 있는 글자를 알려준다.
 * <p>
 * 두음법칙은 끝 글자 → 첫 글자 방향으로 한 번만 적용한다. (력 → 역은 되지만 역 → 력, 리 → 니는 안 됨)
 * 범위는 한글 맞춤법 제10~12항에 나오는 글자로 한정한다.
 * <ul>
 *     <li>제10항: ㄴ + ㅕ·ㅛ·ㅠ·ㅣ → ㅇ (녀 → 여, 니 → 이)</li>
 *     <li>제11항: ㄹ + ㅑ·ㅕ·ㅖ·ㅛ·ㅠ·ㅣ → ㅇ (력 → 역, 리 → 이)</li>
 *     <li>제12항: ㄹ + ㅏ·ㅐ·ㅗ·ㅚ·ㅜ·ㅡ → ㄴ (라 → 나, 로 → 노)</li>
 * </ul>
 * 그 밖의 모음은 바꾸지 않는다. (러, 레, 럐, 뤄, 릐, 녜 등은 한자음에 없고 외래어에만 나온다)
 * 받침은 그대로 둔다. (량 → 양, 년 → 연)
 */
public final class DueumRule {
    private static final char HANGUL_START = '가';
    private static final char HANGUL_END = '힣';
    private static final int JUNG_COUNT = 21;
    private static final int JONG_COUNT = 28;

    // 초성 인덱스 (ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇ…)
    private static final int CHO_NIEUN = 2;
    private static final int CHO_RIEUL = 5;
    private static final int CHO_IEUNG = 11;

    // 중성 인덱스: ㅑ(2) ㅕ(6) ㅖ(7) ㅛ(12) ㅠ(17) ㅣ(20)
    private static final Set<Integer> RIEUL_TO_IEUNG_VOWELS = Set.of(2, 6, 7, 12, 17, 20);
    // 중성 인덱스: ㅏ(0) ㅐ(1) ㅗ(8) ㅚ(11) ㅜ(13) ㅡ(18)
    private static final Set<Integer> RIEUL_TO_NIEUN_VOWELS = Set.of(0, 1, 8, 11, 13, 18);
    // 중성 인덱스: ㅕ(6) ㅛ(12) ㅠ(17) ㅣ(20)
    private static final Set<Integer> NIEUN_TO_IEUNG_VOWELS = Set.of(6, 12, 17, 20);

    private DueumRule() {
    }

    /**
     * 끝 글자로 다음 단어가 시작할 수 있는 글자들. 원래 글자가 항상 첫 번째다.
     * 두음법칙 대상이 아니거나 완성된 한글 음절이 아니면 원래 글자만 돌려준다.
     */
    public static List<Character> allowedFirstChars(char lastChar) {
        if (lastChar < HANGUL_START || lastChar > HANGUL_END) return List.of(lastChar);

        int offset = lastChar - HANGUL_START;
        int cho = offset / (JUNG_COUNT * JONG_COUNT);
        int jung = (offset % (JUNG_COUNT * JONG_COUNT)) / JONG_COUNT;
        int jong = offset % JONG_COUNT;

        Integer convertedCho = convertCho(cho, jung);
        if (convertedCho == null) return List.of(lastChar);

        char converted = (char) (HANGUL_START + (convertedCho * JUNG_COUNT + jung) * JONG_COUNT + jong);
        return List.of(lastChar, converted);
    }

    /**
     * 끝 글자가 lastChar인 단어 뒤에 첫 글자가 firstChar인 단어를 이을 수 있는지.
     */
    public static boolean canFollow(char lastChar, char firstChar) {
        return allowedFirstChars(lastChar).contains(firstChar);
    }

    private static Integer convertCho(int cho, int jung) {
        if (cho == CHO_RIEUL && RIEUL_TO_IEUNG_VOWELS.contains(jung)) return CHO_IEUNG;
        if (cho == CHO_RIEUL && RIEUL_TO_NIEUN_VOWELS.contains(jung)) return CHO_NIEUN;
        if (cho == CHO_NIEUN && NIEUN_TO_IEUNG_VOWELS.contains(jung)) return CHO_IEUNG;
        return null;
    }
}
