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
 */
public record DictionaryEntry(
        String dictionaryCode,
        String name,
        String meaning,
        String partOfSpeech
) {
}
