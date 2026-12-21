package com.back.domain.word.word.entity;

import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * 표준국어대사전에서 가져온 단어를 저장하는 엔티티
 * 사전 API 를 매번 호출하지 않고 DB 에 저장하여 사용하기 위함
 */
@Entity
// 봇이 "이 글자로 시작하는 단어"를 찾는 조회가 가장 잦아서 first_char에 인덱스를 건다.
// columnList에는 자바 필드명이 아니라 DB 컬럼명을 쓴다.
@Table(indexes = @Index(name = "idx_word_first_char", columnList = "first_char"))
@Getter
@NoArgsConstructor // JPA가 리플렉션으로 객체를 만들 때 기본 생성자가 필요하다
public class Word extends BaseEntity {
    // 사전이 뜻풀이마다 붙이는 고유 번호.
    // 같은 글자의 단어(동음이의어)가 여러 건일 수 있어서 name이 아니라 이 값으로 중복을 막는다.
    @Column(nullable = false, unique = true)
    private String dictionaryCode;

    @Column(nullable = false)
    private String name;

    // name에서 계산한 값이다. 조회 조건으로 쓰려고 컬럼으로 따로 둔다.
    @Column(nullable = false, length = 1)
    private String firstChar;

    @Column(nullable = false, length = 1)
    private String lastChar;

    // 뜻풀이는 기본 길이(VARCHAR 255)를 넘을 수 있어서 TEXT로 둔다.
    @Column(nullable = false, columnDefinition = "TEXT")
    private String meaning;

    // 사전이 주는 품사 이름 (예: "명사")
    @Column(nullable = false)
    private String partOfSpeech;

    // 사전의 범주 (예: "일반어", "방언", "북한어", "옛말"). 범주를 저장하기 전에 만든 단어는 null
    private String category;

    // 사전의 전문 분야 (예: "의학"). 전문어가 아니면 빈 문자열, 모르면 null
    private String specialty;

    public Word(String dictionaryCode, String name, String meaning, String partOfSpeech) {
        this(dictionaryCode, name, meaning, partOfSpeech, null, null);
    }

    /**
     * 사전 조회 결과로 단어를 만든다.
     * firstChar, lastChar는 인자로 받지 않고 name에서 계산한다. 따로 받으면 name과 어긋난 값이 들어갈 수 있다.
     *
     * @throws IllegalArgumentException name이 비어 있을 때
     * @throws NullPointerException     dictionaryCode, meaning, partOfSpeech 중 하나가 null일 때
     */
    public Word(String dictionaryCode, String name, String meaning, String partOfSpeech, String category, String specialty) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("단어는 비어 있을 수 없습니다.");
        }
        // 여기서 막지 않으면 null이 든 객체가 만들어지고, 나중에 flush할 때에야 DB의 NOT NULL 제약에서 예외가 난다.
        // 그러면 스택 트레이스가 null을 넣은 곳이 아니라 flush한 곳을 가리켜서 원인을 찾기 어렵다.
        Objects.requireNonNull(dictionaryCode, "dictionaryCode는 null일 수 없습니다.");
        Objects.requireNonNull(meaning, "meaning은 null일 수 없습니다.");
        Objects.requireNonNull(partOfSpeech, "partOfSpeech는 null일 수 없습니다.");

        this.dictionaryCode = dictionaryCode;
        this.name = name;
        this.firstChar = name.substring(0, 1);
        this.lastChar = name.substring(name.length() - 1);
        this.meaning = meaning;
        this.partOfSpeech = partOfSpeech;
        this.category = category;
        this.specialty = specialty;
    }

    // 범주를 저장하기 전에 만든 단어를 사전에서 다시 받았을 때 빈 값을 채운다.
    public void fillCategoryIfAbsent(String category, String specialty) {
        if (this.category == null) {
            this.category = category;
            this.specialty = specialty;
        }
    }
}
