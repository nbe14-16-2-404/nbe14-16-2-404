package com.back.domain.vocabulary.vocabulary.repository;

import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface VocabularyRepository extends JpaRepository<Vocabulary, Long> {
    boolean existsByMemberIdAndWordId(long memberId, long wordId);

    /**
     * 주어진 단어 중 회원의 단어장에 있는 단어의 ID. wordIds가 비어 있으면 부르지 않는다.
     */
    @Query("""
            select v.word.id from Vocabulary v
            where v.member.id = :memberId
            and v.word.id in :wordIds
            """)
    List<Long> findSavedWordIds(
            @Param("memberId") long memberId,
            @Param("wordIds") Collection<Long> wordIds
    );

    /**
     * 회원의 단어장 목록. isMemorized가 null이면 그 조건은 무시한다.
     * kw는 null을 넘기지 않는다. 검색어가 없으면 빈 문자열을 넘겨 모든 단어와 맞게 한다.
     * (PostgreSQL은 null 문자열 파라미터를 bytea로 보내 like 비교에서 오류가 난다. H2는 통과해서 테스트로는 드러나지 않았다)
     * word를 함께 가져와(join fetch) 목록 응답에서 N+1 조회가 생기지 않게 한다.
     */
    @Query(
            value = """
                    select v from Vocabulary v
                    join fetch v.word w
                    where v.member.id = :memberId
                    and (:isMemorized is null or v.isMemorized = :isMemorized)
                    and w.name like concat('%', :kw, '%')
                    """,
            countQuery = """
                    select count(v) from Vocabulary v
                    join v.word w
                    where v.member.id = :memberId
                    and (:isMemorized is null or v.isMemorized = :isMemorized)
                    and w.name like concat('%', :kw, '%')
                    """
    )
    Page<Vocabulary> findPage(
            @Param("memberId") long memberId,
            @Param("isMemorized") Boolean isMemorized,
            @Param("kw") String kw,
            Pageable pageable
    );
}
