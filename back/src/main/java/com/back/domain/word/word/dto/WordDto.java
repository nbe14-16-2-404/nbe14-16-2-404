package com.back.domain.word.word.dto;

import com.back.domain.word.word.entity.Word;

// 단어 응답. 노션 API 명세의 WordDto 기준. 단어장 항목과 대전 턴에서 함께 쓴다.
public record WordDto(
        long id,
        String name,
        String meaning,
        String partOfSpeech
) {
    public WordDto(Word word) {
        this(
                word.getId(),
                word.getName(),
                word.getMeaning(),
                word.getPartOfSpeech()
        );
    }
}
