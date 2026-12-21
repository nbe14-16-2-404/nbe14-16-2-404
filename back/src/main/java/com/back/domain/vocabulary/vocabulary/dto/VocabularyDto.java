package com.back.domain.vocabulary.vocabulary.dto;

import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import com.back.domain.word.word.dto.WordDto;

import java.time.LocalDateTime;

// record라서 JSON 키가 Lombok getter(memorized)가 아니라 컴포넌트 이름(isMemorized) 그대로 나간다.
public record VocabularyDto(
        long id,
        WordDto word,
        boolean isMemorized,
        LocalDateTime createdAt
) {
    public VocabularyDto(Vocabulary vocabulary) {
        this(
                vocabulary.getId(),
                new WordDto(vocabulary.getWord()),
                vocabulary.isMemorized(),
                vocabulary.getCreatedAt()
        );
    }
}
