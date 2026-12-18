package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;

import java.util.Optional;

/**
 * 사전에서 단어를 조회하는 창구.
 * 구현을 바꿔 끼울 수 있게 인터페이스로 둔다.
 * 지금은 FakeDictionaryService만 있고, WORD-41에서 표준국어대사전 API를 부르는 구현을 추가한다.
 */
public interface DictionaryService {
    /**
     * 단어를 사전에서 찾는다. 명사만 돌려준다.
     * 사전에 없는 단어를 입력하는 것은 게임에서 흔한 일이라, 예외를 던지지 않고 빈 Optional을 돌려준다.
     *
     * @param name 찾을 단어 (예: "사과")
     * @return 사전에 명사로 있으면 그 항목, 없거나 명사가 아니면 빈 Optional
     */
    Optional<DictionaryEntry> findNoun(String name);
}
