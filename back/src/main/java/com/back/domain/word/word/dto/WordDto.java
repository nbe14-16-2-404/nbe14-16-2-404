package com.back.domain.word.word.dto;

import com.back.domain.word.word.entity.Word;

// TODO(임시, WORD-8): B 담당 WordDto가 머지되면 이 파일을 지우고 그쪽을 쓴다. Notion 명세의 WordDto 기준.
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
