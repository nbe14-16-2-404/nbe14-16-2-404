package com.back.global.initData;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import com.back.domain.member.member.entity.MemberRole;
import com.back.domain.member.member.service.MemberService;
import com.back.global.app.CustomConfigProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영(prod)이 아닌 환경에서 개발·테스트용 샘플 데이터를 넣는 설정.
 * 서버가 뜰 때 한 번 실행되며, 이미 데이터가 있으면 건너뛴다.
 */
@Profile("!prod")
@Configuration
@RequiredArgsConstructor
public class NotProdInitData {
    // @Transactional은 프록시를 거쳐야 동작하므로, 자기 자신의 프록시(self)를 통해 메서드를 호출한다.
    @Autowired
    @Lazy
    private NotProdInitData self;
    private final MemberService memberService;
    private final CustomConfigProperties customConfigProperties;

    /**
     * 애플리케이션 시작 직후 샘플 데이터 생성 작업을 실행한다.
     */
    @Bean
    ApplicationRunner notProdInitDataApplicationRunner() {
        return args -> {
            self.work1();
            // TODO(팀): 봇이 쓸 시드 단어 등 도메인 샘플 데이터는 work2()를 만들어 여기서 호출
        };
    }

    /**
     * 시스템·관리자·일반 회원 샘플 계정을 만든다.
     * apiKey를 username과 같게 두는 것은 로컬 테스트 편의를 위한 것이다.
     */
    @Transactional
    public void work1() {
        if (memberService.count() > 0) return;

        Member memberSystem = memberService.join("system", "1234", "시스템");
        memberSystem.modifyApiKey(memberSystem.getUsername());
        memberSystem.changeRole(MemberRole.ADMIN);

        Member memberAdmin = memberService.join("admin", "1234", "관리자");
        memberAdmin.modifyApiKey(memberAdmin.getUsername());
        memberAdmin.changeRole(MemberRole.ADMIN);

        Member memberUser1 = memberService.join("user1", "1234", "유저1");
        memberUser1.modifyApiKey(memberUser1.getUsername());

        Member memberUser2 = memberService.join("user2", "1234", "유저2");
        memberUser2.modifyApiKey(memberUser2.getUsername());

        Member memberUser3 = memberService.join("user3", "1234", "유저3");
        memberUser3.modifyApiKey(memberUser3.getUsername());

        // 설정 파일에 정의된 소셜 로그인용 테스트 회원. username은 "제공자__제공자가 준 회원 ID" 형식이다.
        customConfigProperties.getNotProdMembers().forEach(notProdMember -> {
            String[] usernameBits = notProdMember.username().split("__", 2);

            Member socialMember = memberService.join(
                    notProdMember.username(),
                    null,
                    notProdMember.nickname(),
                    notProdMember.profileImgUrl(),
                    MemberProvider.valueOf(usernameBits[0]),
                    usernameBits[1]
            );
            socialMember.modifyApiKey(notProdMember.apiKey());
        });
    }
}
