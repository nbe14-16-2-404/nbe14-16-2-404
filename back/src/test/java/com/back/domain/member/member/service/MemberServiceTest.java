package com.back.domain.member.member.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import com.back.domain.member.member.entity.MemberRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class MemberServiceTest {
    @Autowired
    private MemberService memberService;

    @Test
    @DisplayName("아이디/비밀번호로 가입한 회원은 role이 USER, provider가 LOCAL이고 providerId가 없다.")
    void t1() {
        Member member = memberService.join("usernew", "1234", "무명");

        assertThat(member.getRole()).isEqualTo(MemberRole.USER);
        assertThat(member.getProvider()).isEqualTo(MemberProvider.LOCAL);
        assertThat(member.getProviderId()).isNull();
        assertThat(member.isAdmin()).isFalse();
    }

    @Test
    @DisplayName("샘플 계정 중 system, admin은 role이 ADMIN이고 user1은 USER이다.")
    void t2() {
        assertThat(memberService.findByUsername("system").get().getRole()).isEqualTo(MemberRole.ADMIN);
        assertThat(memberService.findByUsername("admin").get().getRole()).isEqualTo(MemberRole.ADMIN);
        assertThat(memberService.findByUsername("user1").get().getRole()).isEqualTo(MemberRole.USER);
    }

    @Test
    @DisplayName("관리자 여부는 username이 아니라 role로 판단한다.")
    void t3() {
        Member member = memberService.join("usernew", "1234", "무명");

        member.changeRole(MemberRole.ADMIN);

        assertThat(member.isAdmin()).isTrue();
        assertThat(member.getAuthorities())
                .extracting("authority")
                .containsExactly("ROLE_ADMIN");
    }
}
