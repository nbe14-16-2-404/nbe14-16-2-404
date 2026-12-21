package com.back.domain.member.member.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import com.back.domain.member.member.repository.MemberRepository;
import com.back.global.exception.ServiceException;
import com.back.global.rsData.RsData;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MemberService {
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final AuthTokenService authTokenService;
    private static final int PASSWORD_MAX_BYTES = 72;

    private final PasswordEncoder passwordEncoder;

    private final MemberRepository memberRepository;

    public long count() {
        return memberRepository.count();
    }

    public Member join(String username, String password, String nickname) {
        return join(username, password, nickname, null);
    }

    // 아이디/비밀번호 회원가입
    public Member join(String username, String password, String nickname, String profileImgUrl) {
        // "KAKAO__..."처럼 소셜 회원 아이디 형식은 직접 가입에 쓸 수 없다.
        // 미리 차지해 두면 그 소셜 계정으로 처음 로그인하는 사람이 가입하지 못한다.
        if (isSocialUsername(username)) {
            throw new ServiceException("400-1", "사용할 수 없는 아이디입니다.");
        }

        // BCrypt는 72바이트까지만 암호화한다. 넘는 비밀번호는 인코더가 예외를 던져 500이 되므로 여기서 막는다.
        // 글자 수 제한(30자) 안이어도 한글은 한 글자가 3바이트라 25자부터 넘는다.
        if (password != null && password.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES) {
            throw new ServiceException("400-1", "비밀번호는 72바이트 이하여야 합니다. (한글은 한 글자가 3바이트)");
        }

        try {
            return join(username, password, nickname, profileImgUrl, MemberProvider.LOCAL, null);
        } catch (DataIntegrityViolationException e) {
            // 같은 아이디로 동시에 가입하면 둘 다 아래 중복 확인을 통과하고, 늦은 쪽은 DB 유니크 제약에 걸린다.
            // 아이디/비밀번호 가입에서 걸릴 수 있는 유니크 제약은 아이디뿐이다.
            // (apiKey는 무작위 UUID이고, providerId는 null이라 (provider, providerId) 제약에 걸리지 않는다.)
            if (isUniqueViolation(e)) throw usernameAlreadyExists();
            throw e;
        }
    }

    public Member join(
            String username,
            String password,
            String nickname,
            String profileImgUrl,
            MemberProvider provider,
            String providerId
    ) {
        findByUsername(username)
                .ifPresent(_ -> {
                    throw usernameAlreadyExists();
                });

        password = (password != null && !password.isBlank()) ? passwordEncoder.encode(password) : null;

        Member member = new Member(username, password, nickname, profileImgUrl, provider, providerId);

        return memberRepository.save(member);
    }

    public void checkPassword(Member member, String password) {
        if (!passwordEncoder.matches(password, member.getPassword()))
            throw new ServiceException("401-1", "비밀번호가 일치하지 않습니다.");
    }

    public Optional<Member> findByUsername(String username) {
        return memberRepository.findByUsername(username);
    }

    public Optional<Member> findByApiKey(String apiKey) {
        // 로그아웃한 회원은 apiKey가 null이다. 빈 값으로 조회해 그런 회원이 잡히지 않게 한다.
        if (apiKey == null || apiKey.isBlank()) return Optional.empty();

        return memberRepository.findByApiKey(apiKey);
    }

    // 로그아웃하면 apiKey를 지운다. 이 apiKey를 쓰던 모든 기기가 더 이상 accessToken을 재발급받지 못한다.
    @Transactional
    public void deleteApiKey(String apiKey) {
        findByApiKey(apiKey).ifPresent(member -> member.modifyApiKey(null));
    }

    // 로그인할 때마다 apiKey를 새로 발급한다. 이전 apiKey(다른 기기 포함)는 더 이상 쓸 수 없다.
    // 트랜잭션 밖(소셜 로그인 핸들러)에서 불러도 저장되도록 트랜잭션을 직접 건다. 쿠키에는 반환값을 써야 한다.
    @Transactional
    public String reissueApiKey(Member member) {
        member.modifyApiKey(UUID.randomUUID().toString());

        // 응답에 담기는 수정일(modifiedAt)이 저장된 값과 같도록 바로 반영한다.
        return memberRepository.saveAndFlush(member).getApiKey();
    }

    public String genAccessToken(Member member) {
        return authTokenService.genAccessToken(member);
    }

    public Map<String, Object> payload(String accessToken) {
        return authTokenService.payload(accessToken);
    }

    public Optional<Member> findById(long id) {
        return memberRepository.findById(id);
    }

    public List<Member> findAll() {
        return memberRepository.findAll();
    }

    public Optional<Member> findByProviderAndProviderId(MemberProvider provider, String providerId) {
        return memberRepository.findByProviderAndProviderId(provider, providerId);
    }

    // 소셜 회원의 아이디. 소셜 회원은 아이디로 로그인하지 않지만, username이 유니크라 겹치지 않는 값을 만들어 둔다.
    public static String socialUsername(MemberProvider provider, String providerId) {
        return "%s__%s".formatted(provider.name(), providerId);
    }

    private boolean isSocialUsername(String username) {
        return Arrays.stream(MemberProvider.values())
                .filter(provider -> provider != MemberProvider.LOCAL)
                .anyMatch(provider -> username.startsWith(provider.name() + "__"));
    }

    // 소셜 로그인 회원을 (provider, providerId)로 찾는다.
    // 처음이면 가입시키고, 이미 있으면 닉네임·프로필 이미지를 갱신한다.
    public RsData<Member> modifyOrJoin(
            MemberProvider provider,
            String providerId,
            String nickname,
            String profileImgUrl
    ) {
        Member member = findByProviderAndProviderId(provider, providerId)
                .or(() -> linkOldSocialMember(provider, providerId))
                .orElse(null);

        if (member == null) {
            member = join(socialUsername(provider, providerId), null, nickname, profileImgUrl, provider, providerId);
            return new RsData<>("201-1", "회원가입이 완료되었습니다.", member);
        }

        modify(member, nickname, profileImgUrl);

        return new RsData<>("200-1", "회원 정보가 수정되었습니다.", member);
    }

    // provider 컬럼이 생기기 전에 가입한 소셜 회원은 provider가 LOCAL, providerId가 null로 남아 있다.
    // 그런 회원을 소셜 아이디(username)로 찾아 provider, providerId를 채워 준다.
    // 비밀번호가 있는 회원은 누군가 직접 가입한 계정이므로 소셜 계정과 잇지 않는다.
    private Optional<Member> linkOldSocialMember(MemberProvider provider, String providerId) {
        return findByUsername(socialUsername(provider, providerId))
                .filter(Member::isUnlinkedSocialMember)
                .map(member -> {
                    member.linkSocialAccount(provider, providerId);
                    return member;
                });
    }

    private void modify(Member member, String nickname, String profileImgUrl) {
        member.modify(nickname, profileImgUrl);
    }

    private ServiceException usernameAlreadyExists() {
        return new ServiceException("409-1", "이미 존재하는 아이디입니다.");
    }

    // 유니크 위반은 SQL 표준 상태 코드 23505로 판별한다. 테스트의 H2와 운영의 PostgreSQL이 같은 코드를 쓴다.
    private static boolean isUniqueViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sqlException && UNIQUE_VIOLATION_SQL_STATE.equals(sqlException.getSQLState()))
                return true;
        }

        return false;
    }
}
