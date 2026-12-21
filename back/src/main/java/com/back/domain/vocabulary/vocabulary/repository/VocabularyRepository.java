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
     * 회원의 단어장 목록. isMemorized·kw가 null이면 그 조건은 무시한다.
     * <p>
     * kw가 null이면 빈 문자열로 바꿔 쿼리(findPageByKeyword)에 넘긴다. like '%%'는 모든 단어와 맞는다.
     * 쿼리에 null을 넘기면 PostgreSQL은 null 문자열 파라미터를 bytea로 보내 like 비교에서 오류(500)가 나고,
     * H2는 오류 없이 0건을 돌려준다. 그래서 null이 쿼리까지 가지 않게 여기서 막는다.
     */
    default Page<Vocabulary> findPage(long memberId, Boolean isMemorized, String kw, Pageable pageable) {
        return findPageByKeyword(memberId, isMemorized, kw == null ? "" : kw, pageable);
    }

    /**
     * findPage가 부르는 실제 쿼리. kw는 null이 아니어야 한다. 직접 부르지 말고 findPage를 쓴다.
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
    Page<Vocabulary> findPageByKeyword(
            @Param("memberId") long memberId,
            @Param("isMemorized") Boolean isMemorized,
            @Param("kw") String kw,
            Pageable pageable
    );
}
