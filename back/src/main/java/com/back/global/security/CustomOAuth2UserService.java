package com.back.global.security;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.entity.MemberProvider;
import com.back.domain.member.member.service.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CustomOAuth2UserService extends DefaultOAuth2UserService {
    private final MemberService memberService;

    // 소셜 로그인 제공자로부터 사용자 정보를 조회한다.
    @Override
    @Transactional
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = super.loadUser(userRequest);

        String oauthUserId = "";
        String providerTypeCode = userRequest.getClientRegistration().getRegistrationId().toUpperCase(Locale.ROOT);

        String nickname = "";
        String profileImgUrl = "";

        switch (providerTypeCode) {
            case "KAKAO" -> {
                Map<String, Object> attributes = oAuth2User.getAttributes();
                if (!(attributes.get("properties") instanceof Map<?, ?> attributesProperties)) {
                    throw new OAuth2AuthenticationException("invalid_user_info_response");
                }

                oauthUserId = oAuth2User.getName();
                nickname = (String) attributesProperties.get("nickname");
                profileImgUrl = (String) attributesProperties.get("profile_image");
            }
            case "NAVER" -> {
                Map<String, Object> attributes = oAuth2User.getAttributes();
                if (!(attributes.get("response") instanceof Map<?, ?> attributesProperties)) {
                    throw new OAuth2AuthenticationException("invalid_user_info_response");
                }

                oauthUserId = (String) attributesProperties.get("id");
                nickname = (String) attributesProperties.get("nickname");
                profileImgUrl = (String) attributesProperties.get("profile_image");
            }
            case "GOOGLE" -> {
                Map<String, Object> attributes = oAuth2User.getAttributes();

                oauthUserId = oAuth2User.getName();
                nickname = (String) attributes.get("name");
                profileImgUrl = (String) attributes.get("picture");
            }
        }

        String username = providerTypeCode + "__%s".formatted(oauthUserId);
        String password = "";
        MemberProvider provider = MemberProvider.valueOf(providerTypeCode);
        Member member = memberService
                .modifyOrJoin(username, password, nickname, profileImgUrl, provider, oauthUserId)
                .data();

        return new SecurityUser(
                member.getId(),
                member.getUsername(),
                member.getName(),
                member.getAuthorities()
        );
    }
}
