package com.back.domain.word.word.dto;

/**
 * 사전에서 조회한 단어 한 건.
 * Word 엔티티를 그대로 돌려주지 않는 이유: 사전 조회는 "찾기"만 하고, DB에 저장할지는 호출하는 쪽이 정한다.
 * 엔티티를 돌려주면 아직 저장되지 않은(id가 없는) Word가 돌아다니게 된다.
 *
 * @param dictionaryCode 사전이 뜻풀이마다 붙이는 고유 번호
 * @param name           단어 (예: "사과")
 * @param meaning        뜻풀이
 * @param partOfSpeech   품사 이름 (예: "명사")
 * @param category       사전의 범주 (예: "일반어", "방언", "북한어", "옛말"). 모르면 null
 * @param specialty      사전의 전문 분야 (예: "의학"). 전문어가 아니면 빈 문자열, 모르면 null
 */
public record DictionaryEntry(
        String dictionaryCode,
        String name,
        String meaning,
        String partOfSpeech,
        String category,
        String specialty
) {
    private static final String GENERAL_CATEGORY = "일반어";
    // 쉬운 단어로 치는 최대 글자 수
    private static final int EASY_MAX_LENGTH = 3;

    // 범주와 전문 분야를 모르는 항목 (가짜 사전, 범주를 저장하기 전의 단어)
    public DictionaryEntry(String dictionaryCode, String name, String meaning, String partOfSpeech) {
        this(dictionaryCode, name, meaning, partOfSpeech, null, null);
    }

    /**
     * 쉬움 난이도의 봇이 낼 만한 단어인지. 일반어이고, 전문어가 아니며, 짧은 단어다.
     * 사전에는 단어의 등급이나 사용 빈도가 없어서, 사전이 주는 정보로 어려운 단어(전문어, 방언, 북한어, 옛말, 긴 단어)를 걸러 내는 방식이다.
     * 범주를 모르는 단어는 쉬운 단어로 치지 않는다.
     */
    public boolean isEasy() {
        return GENERAL_CATEGORY.equals(category)
                && (specialty == null || specialty.isBlank())
                && name.length() <= EASY_MAX_LENGTH;
    }
}
