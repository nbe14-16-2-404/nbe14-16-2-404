package com.back.domain.member.member.repository;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByUsername(String username);

    Optional<Member> findByApiKey(String apiKey);

    // 소셜 회원 조회. (provider, providerId)는 유니크하다.
    Optional<Member> findByProviderAndProviderId(MemberProvider provider, String providerId);
}
