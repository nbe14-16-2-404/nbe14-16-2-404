package com.back.domain.vocabulary.vocabulary.repository;

import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VocabularyRepository extends JpaRepository<Vocabulary, Long> {
    boolean existsByMemberIdAndWordId(long memberId, long wordId);

    /**
     * 회원의 단어장 목록. isMemorized·kw가 null이면 그 조건은 무시한다.
     * word를 함께 가져와(join fetch) 목록 응답에서 N+1 조회가 생기지 않게 한다.
     */
    @Query(
            value = """
                    select v from Vocabulary v
                    join fetch v.word w
                    where v.member.id = :memberId
                    and (:isMemorized is null or v.isMemorized = :isMemorized)
                    and (:kw is null or w.name like concat('%', :kw, '%'))
                    """,
            countQuery = """
                    select count(v) from Vocabulary v
                    join v.word w
                    where v.member.id = :memberId
                    and (:isMemorized is null or v.isMemorized = :isMemorized)
                    and (:kw is null or w.name like concat('%', :kw, '%'))
                    """
    )
    Page<Vocabulary> findPage(
            @Param("memberId") long memberId,
            @Param("isMemorized") Boolean isMemorized,
            @Param("kw") String kw,
            Pageable pageable
    );
}
