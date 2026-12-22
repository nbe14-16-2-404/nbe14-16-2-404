package com.back.domain.play.game.dto;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;

import java.time.LocalDateTime;

/** 목록·상세에 쓰는 게임 정보. 맵과 스크립트는 넣지 않는다. (스크립트는 서버 규칙이라 주인만 본다) */
public record GameAppDto(
        long id,
        LocalDateTime createdAt,
        LocalDateTime publishedAt,
        long ownerId,
        String ownerName,
        String title,
        String description,
        String dimension,
        GameAppStatus status,
        int publishedVersion,
        int maxPlayers
) {
    public GameAppDto(GameApp gameApp) {
        this(
                gameApp.getId(),
                gameApp.getCreatedAt(),
                gameApp.getPublishedAt(),
                gameApp.getOwner().getId(),
                gameApp.getOwner().getName(),
                gameApp.getTitle(),
                gameApp.getDescription(),
                gameApp.getDimension(),
                gameApp.getStatus(),
                gameApp.getPublishedVersion(),
                gameApp.getMaxPlayers()
        );
    }
}
