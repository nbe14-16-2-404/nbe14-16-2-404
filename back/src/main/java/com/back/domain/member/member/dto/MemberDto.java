package com.back.domain.member.member.dto;

import com.back.domain.member.member.entity.Member;

import java.time.LocalDateTime;

public class MemberDto {
    public final int id;
    public final LocalDateTime createDate;
    public final LocalDateTime modifyDate;
    public final String name;
    public final boolean isAdmin;
    public final String profileImgUrl;

    public MemberDto(Member member) {
        this.id = member.getId();
        this.createDate = member.getCreateDate();
        this.modifyDate = member.getModifyDate();
        this.name = member.getName();
        this.isAdmin = member.isAdmin();
        this.profileImgUrl = member.getProfileImgUrlOrDefault();
    }
}
