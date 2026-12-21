package com.back.domain.member.member.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import com.back.domain.member.member.entity.MemberRole;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.doReturn;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class MemberServiceTest {
    @Autowired
    private MemberService memberService;
    @MockitoSpyBean
    private MemberRepository memberRepository;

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
                .modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null)
                .data();

        assertThat(member.getUsername()).isEqualTo("KAKAO__12345");

        assertThat(member.getRole()).isEqualTo(MemberRole.USER);
        assertThat(member.getProvider()).isEqualTo(MemberProvider.KAKAO);
        assertThat(member.getProviderId()).isEqualTo("12345");
        assertThat(member.getPassword()).isNull();
    }

    @Test
    @DisplayName("소셜 로그인으로 다시 들어오면 새로 가입하지 않고, 같은 회원의 닉네임·프로필 이미지를 갱신한다.")
    void t9() {
        Member joined = memberService
                .modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null)
                .data();
        long memberCount = memberService.count();

        var rsData = memberService.modifyOrJoin(MemberProvider.KAKAO, "12345", "새 닉네임", "/new.png");

        assertThat(rsData.resultCode()).isEqualTo("200-1");
        assertThat(rsData.data()).isEqualTo(joined);
        assertThat(rsData.data().getNickname()).isEqualTo("새 닉네임");
        assertThat(rsData.data().getProfileImgUrl()).isEqualTo("/new.png");
        assertThat(memberService.count()).isEqualTo(memberCount);
    }

    @Test
    @DisplayName("소셜 회원은 username이 아니라 (provider, providerId)로 찾는다.")
    void t10() {
        // username이 소셜 아이디 형식과 달라도 (provider, providerId)가 같으면 같은 회원이다.
        Member joined = memberService.join("renamed-user", null, "카카오 회원", null, MemberProvider.KAKAO, "12345");

        Member found = memberService
                .modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null)
                .data();

        assertThat(found).isEqualTo(joined);
    }

    @Test
    @DisplayName("providerId가 같아도 provider가 다르면 다른 회원이다.")
    void t11() {
        Member kakao = memberService.modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null).data();
        Member naver = memberService.modifyOrJoin(MemberProvider.NAVER, "12345", "네이버 회원", null).data();

        assertThat(naver).isNotEqualTo(kakao);
        assertThat(naver.getUsername()).isEqualTo("NAVER__12345");
    }

    @Test
    @DisplayName("소셜 회원 아이디 형식으로는 직접 가입할 수 없다.")
    void t12() {
        assertThatThrownBy(() -> memberService.join("KAKAO__12345", "1234", "가짜"))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("400-1");

        // 미리 차지할 수 없으므로, 그 소셜 계정으로 처음 로그인하는 사람은 정상으로 가입된다.
        Member member = memberService.modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null).data();

        assertThat(member.getProvider()).isEqualTo(MemberProvider.KAKAO);
    }

    @Test
    @DisplayName("provider 컬럼이 생기기 전에 가입한 소셜 회원은 소셜 아이디로 찾아 provider, providerId를 채운다.")
    void t13() {
        // 옛 소셜 회원: 비밀번호가 없고 provider는 기본값 LOCAL, providerId는 null
        Member old = memberService.join("KAKAO__12345", null, "옛 카카오 회원", null, MemberProvider.LOCAL, null);
        long memberCount = memberService.count();

        var rsData = memberService.modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null);

        assertThat(rsData.resultCode()).isEqualTo("200-1");
        assertThat(rsData.data()).isEqualTo(old);
        assertThat(old.getProvider()).isEqualTo(MemberProvider.KAKAO);
        assertThat(old.getProviderId()).isEqualTo("12345");
        assertThat(memberService.count()).isEqualTo(memberCount);
        assertThat(memberService.findByProviderAndProviderId(MemberProvider.KAKAO, "12345")).contains(old);
    }

    @Test
    @DisplayName("비밀번호가 있는 회원은 아이디가 소셜 형식이어도 소셜 계정과 잇지 않는다.")
    void t14() {
        // 가입 차단이 생기기 전에 누군가 소셜 아이디 형식으로 직접 가입해 둔 경우
        Member squatter = memberService.join("KAKAO__12345", "1234", "가짜", null, MemberProvider.LOCAL, null);

        assertThatThrownBy(() -> memberService.modifyOrJoin(MemberProvider.KAKAO, "12345", "카카오 회원", null))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("409-1");

        assertThat(squatter.getProvider()).isEqualTo(MemberProvider.LOCAL);
        assertThat(squatter.getProviderId()).isNull();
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

    @Test
    @DisplayName("가입, 아이디 중복 확인을 통과했어도 DB 유니크 제약에 걸리면 500이 아니라 409-1")
    void t15() {
        // 같은 아이디로 동시에 들어온 두 가입 요청이 모두 사전 확인을 통과한 상황을 만든다.
        doReturn(Optional.empty()).when(memberRepository).findByUsername("user1");

        ServiceException e = catchThrowableOfType(
                ServiceException.class,
                () -> memberService.join("user1", "1234", "동시 가입")
        );

        assertThat(e).isNotNull();
        assertThat(e.getRsData().resultCode()).isEqualTo("409-1");
        assertThat(e.getRsData().msg()).isEqualTo("이미 존재하는 아이디입니다.");
    }
}
