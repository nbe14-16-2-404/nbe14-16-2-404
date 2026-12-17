package com.back.domain.member.member.dto;

import com.back.domain.member.member.entity.Member;

import java.time.LocalDateTime;

public class MemberDto {
    public final long id;
    public final LocalDateTime createdAt;
    public final LocalDateTime modifiedAt;
    public final String name;
    public final boolean isAdmin;
    public final String profileImgUrl;

    public MemberDto(Member member) {
        this.id = member.getId();
        this.createdAt = member.getCreatedAt();
        this.modifiedAt = member.getModifiedAt();
        this.name = member.getName();
        this.isAdmin = member.isAdmin();
        this.profileImgUrl = member.getProfileImgUrlOrDefault();
    }
}
