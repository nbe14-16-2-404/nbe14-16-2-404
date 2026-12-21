package com.back.domain.word.word.repository;

import com.back.domain.word.word.entity.Word;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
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

    /**
     * 사전 고유 번호 여러 개로 한 번에 찾는다. 사전 API에서 받은 단어 중 이미 저장한 것을 가려낼 때 쓴다.
     * 번호마다 따로 조회(N+1)하지 않으려는 것이다.
     */
    List<Word> findByDictionaryCodeIn(Collection<String> dictionaryCodes);

    /**
     * 글자가 같은 단어 중 가장 먼저 저장된 것을 찾는다. 사전 API를 부르기 전에 이미 아는 단어인지 확인할 때 쓴다.
     * 글자가 같은 다른 뜻의 단어(동음이의어)가 여러 건일 수 있어서 한 건으로 좁힌다.
     */
    Optional<Word> findFirstByNameOrderByIdAsc(String name);

    /**
     * 그 글자로 시작하는 단어를 모두 찾는다. 봇이 낼 단어 후보를 구할 때 쓴다. (first_char 인덱스를 탄다)
     */
    List<Word> findByFirstChar(String firstChar);

    /**
     * 그 글자로 시작하는 단어의 수. 봇 후보가 DB에 충분히 쌓였는지 볼 때 쓴다. (단어를 읽어 오지 않고 수만 센다)
     */
    long countByFirstChar(String firstChar);

    /**
     * 그 글자로 시작하는 단어 중 사전의 범주를 아는 단어의 수.
     */
    long countByFirstCharAndCategoryIsNotNull(String firstChar);
}
