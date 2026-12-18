package com.back.domain.word.word.repository;

import com.back.domain.word.word.entity.Word;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Word 조회·저장.
 * 조회 메서드는 실제로 쓰는 기능이 생길 때 그 티켓에서 추가한다.
 */
public interface WordRepository extends JpaRepository<Word, Long> {
    /**
     * 사전 고유 번호로 단어를 찾는다. 이미 저장한 단어인지 확인할 때 쓴다.
     * dictionaryCode가 유니크라서 결과는 많아야 한 건이다.
     */
    Optional<Word> findByDictionaryCode(String dictionaryCode);
}
