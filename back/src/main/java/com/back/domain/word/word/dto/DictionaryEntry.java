package com.back.domain.word.word.dto;

import com.back.domain.word.word.entity.Word;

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
     * DB에 저장된 Word를 사전 항목으로 바꾼다. (DB에서 찾은 단어를 사전에서 찾은 단어와 같은 형식으로 돌려줄 때)
     * Word에서 바꾸는 곳은 모두 이 메서드를 쓴다. 필드가 늘면 여기 한 곳만 고치면 된다.
     * 여러 곳에 복사해 두면 한 곳을 빠뜨려도 컴파일 오류 없이 새 필드가 null로 채워져 조용히 틀린 값이 나간다. (WORD-68)
     * <p>
     * 서비스가 아니라 여기 두는 이유: StdictDictionaryService와 BotWordSelector가 함께 쓰는데,
     * 한쪽 서비스에 두면 다른 서비스가 그 서비스에 기대게 된다. 바뀌는 대상인 이 레코드에 두면 그런 의존이 생기지 않는다.
     */
    public static DictionaryEntry from(Word word) {
        return new DictionaryEntry(
                word.getDictionaryCode(),
                word.getName(),
                word.getMeaning(),
                word.getPartOfSpeech(),
                word.getCategory(),
                word.getSpecialty()
        );
    }

    /**
     * 이 사전 항목으로 저장할 새 Word를 만든다. (아직 저장하지 않았다. 저장은 부르는 쪽이 한다)
     * 사전 항목에서 Word를 만드는 곳은 모두 이 메서드를 쓴다. 필드가 늘면 from과 함께 여기만 고친다. (WORD-68)
     * 한 곳을 빠뜨리면 새 필드가 컴파일 오류 없이 null로 DB에 저장된다.
     * <p>
     * Word.from(DictionaryEntry)로 두지 않은 이유: 엔티티는 가장 안쪽 계층이라 DTO를 모르는 게 좋다.
     * 두 방향의 변환을 이 레코드에 짝으로 두면 필드가 늘 때 한 파일에서 함께 고치게 된다.
     */
    public Word toWord() {
        return new Word(dictionaryCode, name, meaning, partOfSpeech, category, specialty);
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
