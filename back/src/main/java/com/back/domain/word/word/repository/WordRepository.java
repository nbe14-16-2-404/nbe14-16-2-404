package com.back.domain.word.word.repository;

import com.back.domain.word.word.entity.Word;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    /**
     * 끝 글자를 많이 나온 순으로 중복 없이 찾는다. 봇이 자주 이을 글자부터 단어를 미리 받을 때 쓴다.
     */
    @Query("""
            select w.lastChar from Word w
            group by w.lastChar
            order by count(w) desc, w.lastChar
            """)
    List<String> findLastCharsOrderByFrequency();

    /**
     * 범주를 아는 단어가 enough 개 이상인 첫 글자를 찾는다. 이미 충분한 글자를 다시 받지 않으려고 쓴다.
     */
    @Query("""
            select w.firstChar from Word w
            where w.category is not null
            group by w.firstChar
            having count(w) >= :enough
            """)
    List<String> findFirstCharsWithEnoughWords(@Param("enough") long enough);

    /**
     * 검색어가 이름에 들어 있는 단어를 찾는다. 단어 검색 API가 쓴다.
     * <p>
     * 정렬은 짧은 이름 → 가나다순 → 저장 순이다. 검색어와 똑같은 단어는 검색어를 포함하는 단어 중 가장 짧으므로 맨 앞에 온다.
     * 정렬을 쿼리에 적었으므로 Pageable에는 정렬을 넣지 않는다.
     * <p>
     * 앞에도 %가 붙는 LIKE라서 인덱스를 타지 않고 전체를 훑는다. 단어 수가 많아지면 느려질 수 있다.
     * kw에 든 %와 _는 "아무 글자"로 해석되므로, 호출하는 쪽이 한글만 넘겨야 한다.
     * <p>
     * countQuery를 따로 적은 이유: 전체 건수를 세는 쿼리에는 order by가 필요 없다.
     */
    @Query(
            value = """
                    select w from Word w
                    where w.name like concat('%', :kw, '%')
                    order by length(w.name), w.name, w.id
                    """,
            countQuery = """
                    select count(w) from Word w
                    where w.name like concat('%', :kw, '%')
                    """
    )
    Page<Word> search(@Param("kw") String kw, Pageable pageable);
}
