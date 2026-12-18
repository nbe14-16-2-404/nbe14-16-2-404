package com.back.domain.member.member.entity;

import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(
        name = "uk_member_provider_provider_id",
        columnNames = {"provider", "provider_id"}
))
@Getter
@NoArgsConstructor
public class Member extends BaseEntity {
    @Column(unique = true)
    private String username;
    private String password;
    private String nickname;
    @Column(unique = true)
    private String apiKey;
    private String profileImgUrl;

    // 기본값(@ColumnDefault)은 이미 회원이 있는 테이블에 컬럼을 추가할 때 기존 행을 채우기 위한 것이다.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @ColumnDefault("'USER'")
    private MemberRole role = MemberRole.USER;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @ColumnDefault("'LOCAL'")
    private MemberProvider provider = MemberProvider.LOCAL;

    // 소셜 회원만 값이 있다. (provider, providerId)는 유니크하다.
    private String providerId;

    // accessToken에 담긴 정보로 회원을 복원할 때 쓴다. (DB 조회 없음)
    public Member(long id, String username, String nickname, MemberRole role) {
        setId(id);
        this.username = username;
        this.nickname = nickname;
        this.role = role;
    }

    // 아이디/비밀번호 회원
    public Member(String username, String password, String nickname, String profileImgUrl) {
        this(username, password, nickname, profileImgUrl, MemberProvider.LOCAL, null);
    }

    public Member(
            String username,
            String password,
            String nickname,
            String profileImgUrl,
            MemberProvider provider,
            String providerId
    ) {
        this.username = username;
        this.password = password;
        this.nickname = nickname;
        this.profileImgUrl = profileImgUrl;
        this.apiKey = UUID.randomUUID().toString();
        this.provider = provider;
        this.providerId = providerId;
    }

    public String getName() {
        return nickname;
    }

    public void modifyApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public void changeRole(MemberRole role) {
        this.role = role;
    }

    // provider 컬럼이 생기기 전에 가입한 소셜 회원에게 소셜 계정 정보를 채운다.
    public void linkSocialAccount(MemberProvider provider, String providerId) {
        this.provider = provider;
        this.providerId = providerId;
    }

    // provider 컬럼이 생기기 전에 가입한 소셜 회원인지: 비밀번호 없이 LOCAL로 남아 있다.
    public boolean isUnlinkedSocialMember() {
        return provider == MemberProvider.LOCAL && providerId == null && password == null;
    }

    public void modify(String nickname, String profileImgUrl) {
        this.nickname = nickname;
        this.profileImgUrl = profileImgUrl;
    }

    public String getProfileImgUrlOrDefault() {
        if (profileImgUrl == null)
            return "https://placehold.co/600x600?text=U_U";

        return profileImgUrl;
    }

    public boolean isAdmin() {
        return role == MemberRole.ADMIN;
    }

    public Collection<? extends GrantedAuthority> getAuthorities() {
        return getAuthoritiesAsStringList()
                .stream()
                .map(SimpleGrantedAuthority::new)
                .toList();
    }

    private List<String> getAuthoritiesAsStringList() {
        List<String> authorities = new ArrayList<>();

        if (isAdmin())
            authorities.add("ROLE_ADMIN");

        return authorities;
    }
}
