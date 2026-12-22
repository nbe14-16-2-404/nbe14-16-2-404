package com.back.domain.word.word.dto;

import com.back.domain.word.word.entity.Word;

import java.util.regex.Pattern;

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
 * @param specialty      사전의 전문 분야 (예: "의학"). 전문어가 아니면 빈 문자열, 모르면 null.
 *                       표준국어대사전 검색 응답에는 전문 분야가 오지 않아서, 실제 사전에서 받은 단어는 늘 빈 문자열이다.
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
    // 인명의 뜻풀이에 붙는 생몰년. 예: "조선 중기의 문신(1536~1584).", "(?~?)", "(B.C.384~B.C.322)", "(1946~ )"
    // 연도가 아닌 범위("(1~10일)", "(3~4개)", "(100~200명)")까지 잡지 않도록 좁게 본다.
    // 앞: 3~4자리 연도, 물음표, B.C.가 붙은 연도만. 뒤: 연도나 물음표만 오거나 비어 있고, 다른 글자(단위)가 붙지 않는다.
    // 그래서 기원후 두 자리 연도에 태어난 사람("(37~68)")은 놓친다.
    // 연도 뒤의 물음표는 추정 연도다. 예: "(1564?~1615)", "(1538~1593?)", "(B.C.4?~A.D.30)"
    // (사전이 이 표기를 실제로 쓰는지는 확인하지 못했다. 쓰지 않더라도 잘못 걸리는 뜻풀이가 늘지는 않는다)
    private static final Pattern LIFE_SPAN = Pattern.compile(
            "\\((?:(?:B\\.C\\.[0-9]{1,4}|[0-9]{3,4})\\??|\\?)~\\s*(?:(?:B\\.C\\.|A\\.D\\.)?[0-9]{1,4})?\\??\\s*\\)"
    );
    // 뜻을 풀지 않고 다른 단어를 가리키기만 하는 뜻풀이. 예: "‘가위’의 방언(경상).", "‘설거지’의 잘못.", "→ 설거지."
    private static final Pattern REFERENCE = Pattern.compile("^(?:→|[‘'][^’']+[’']의 (?:방언|북한어|옛말|잘못))");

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
     * 쉬움 난이도의 봇이 낼 만한 단어인지. 일반어이고, 전문어가 아니며, 짧고, 낯선 단어(isObscure)가 아니다.
     * 사전에는 단어의 등급이나 사용 빈도가 없어서, 사전이 주는 정보로 어려운 단어(전문어, 방언, 북한어, 옛말, 긴 단어, 인명)를 걸러 내는 방식이다.
     * 범주를 모르는 단어는 쉬운 단어로 치지 않는다.
     * <p>
     * 한계: 일반어이고 짧지만 잘 쓰지 않는 한자어는 여기서 걸러지지 않는다. 사용 빈도를 알 수 없어서다.
     */
    public boolean isEasy() {
        return GENERAL_CATEGORY.equals(category)
                && (specialty == null || specialty.isBlank())
                && name.length() <= EASY_MAX_LENGTH
                && !isObscure();
    }

    /**
     * 뜻풀이로 보아 사용자가 처음 볼 만한 단어인지. 인명이거나, 다른 단어를 가리키기만 하는 항목(방언, 북한어, 옛말, 비표준어)이다. (WORD-73)
     * 뜻풀이만 보는 이유: 검색 응답에는 전문 분야가 오지 않고 인명도 범주가 "일반어"라서, 범주와 전문 분야로는 인명을 가려낼 수 없다.
     * 범주를 저장하기 전에 쌓인 단어도 뜻풀이는 있으므로 함께 가려낼 수 있다.
     * <p>
     * 뜻풀이의 모양은 실제 응답 몇 건으로 확인했다. (예: "조선 중기의 문신·학자(1536~1584).", "신라의 학자(?~859).", "→ 설거지.")
     * 한계: 다르게 적힌 인명, 지명("우리나라 중부에 있는 시."), 낯선 한자어는 걸러지지 않는다.
     * 인명이 아니어도 뜻풀이에 "(1950~1953)" 같은 연도 기간이 있으면 걸러진다. (생몰년과 모양이 같아 구분할 수 없다)
     */
    public boolean isObscure() {
        if (meaning == null) {
            return false;
        }

        return LIFE_SPAN.matcher(meaning).find() || REFERENCE.matcher(meaning.strip()).find();
    }
}
