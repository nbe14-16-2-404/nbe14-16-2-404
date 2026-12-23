package com.back.domain.member.member.repository;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByUsername(String username);

    Optional<Member> findByApiKey(String apiKey);

    // 소셜 회원 조회. (provider, providerId)는 유니크하다.
    Optional<Member> findByProviderAndProviderId(MemberProvider provider, String providerId);

    /**
     * 닉네임에 검색어가 들어간 회원을 찾는다. (친구 추가용, 대소문자 구분 없음)
     * 검색어와 닉네임이 똑같은(대소문자만 다른 것 포함) 회원을 먼저, 그다음 닉네임 순으로 준다.
     * 운영 계정(관리자·시스템)은 친구로 추가할 대상이 아니라 일반 회원만 찾는다.
     *
     * @param excludedId 결과에서 뺄 회원 ID (검색하는 본인)
     * @param pattern    like에 쓸 검색어. %, _, !는 !로 이스케이프해서 넘긴다.
     * @param nickname   입력한 검색어 그대로. 똑같은 닉네임을 앞에 두는 데 쓴다.
     */
    @Query(
            value = """
                    select m from Member m
                    where m.id <> :excludedId
                      and m.role = com.back.domain.member.member.entity.MemberRole.USER
                      and lower(m.nickname) like lower(concat('%', :pattern, '%')) escape '!'
                    order by case when lower(m.nickname) = lower(:nickname) then 0 else 1 end, m.nickname asc, m.id asc
                    """,
            countQuery = """
                    select count(m) from Member m
                    where m.id <> :excludedId
                      and m.role = com.back.domain.member.member.entity.MemberRole.USER
                      and lower(m.nickname) like lower(concat('%', :pattern, '%')) escape '!'
                    """
    )
    Page<Member> searchByNickname(
            @Param("excludedId") long excludedId,
            @Param("pattern") String pattern,
            @Param("nickname") String nickname,
            Pageable pageable
    );
}
