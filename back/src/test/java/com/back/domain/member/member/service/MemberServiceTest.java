package com.back.domain.member.member.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import com.back.domain.member.member.entity.MemberRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    @DisplayName("apiKey를 재발급하면 새 값으로만 회원을 찾을 수 있다.")
    void t7() {
        Member member = memberService.findByUsername("user1").get();
        String oldApiKey = member.getApiKey();

        String newApiKey = memberService.reissueApiKey(member);

        assertThat(newApiKey).isNotBlank().isNotEqualTo(oldApiKey);
        assertThat(memberService.findByApiKey(newApiKey)).contains(member);
        assertThat(memberService.findByApiKey(oldApiKey)).isEmpty();
    }

    @Test
    @DisplayName("apiKey가 비어 있으면 회원을 찾지 않는다. (로그아웃해 apiKey가 없는 회원이 잡히지 않는다)")
    void t8() {
        Member member = memberService.findByUsername("user1").get();
        memberService.deleteApiKey(member.getApiKey());

        assertThat(member.getApiKey()).isNull();
        assertThat(memberService.findByApiKey(null)).isEmpty();
        assertThat(memberService.findByApiKey("")).isEmpty();
    }

    @Test
    @DisplayName("소셜 로그인으로 처음 들어온 회원은 provider와 providerId가 저장된다.")
    void t4() {
        Member member = memberService
                .modifyOrJoin("KAKAO__12345", "", "카카오 회원", null, MemberProvider.KAKAO, "12345")
                .data();

        assertThat(member.getRole()).isEqualTo(MemberRole.USER);
        assertThat(member.getProvider()).isEqualTo(MemberProvider.KAKAO);
        assertThat(member.getProviderId()).isEqualTo("12345");
        assertThat(member.getPassword()).isNull();
    }

    @Test
    @DisplayName("소셜 로그인 샘플 계정은 username에 맞는 provider와 providerId를 가진다.")
    void t5() {
        Member member = memberService.findByUsername("KAKAO__sample1").get();

        assertThat(member.getProvider()).isEqualTo(MemberProvider.KAKAO);
        assertThat(member.getProviderId()).isEqualTo("sample1");
    }

    @Test
    @DisplayName("같은 provider와 providerId를 가진 회원은 중복 저장되지 않는다.")
    void t6() {
        memberService.join("KAKAO__12345", null, "카카오 회원", null, MemberProvider.KAKAO, "12345");

        assertThatThrownBy(() ->
                memberService.join("other-username", null, "다른 회원", null, MemberProvider.KAKAO, "12345")
        )
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
