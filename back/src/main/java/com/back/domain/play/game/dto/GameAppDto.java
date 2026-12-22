package com.back.domain.play.game.dto;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.entity.GameVersion;

import java.time.LocalDateTime;

/** 목록·상세에 쓰는 게임 정보. 맵과 스크립트는 넣지 않는다. (스크립트는 서버 규칙이라 주인만 본다) */
public record GameAppDto(
        long id,
        LocalDateTime createdAt,
        LocalDateTime publishedAt,
        long ownerId,
        String ownerName,
        boolean official,
        String title,
        String description,
        String dimension,
        GameAppStatus status,
        int publishedVersion,
        int maxPlayers
) {
    public GameAppDto(GameApp gameApp) {
        this(gameApp, gameApp.getTitle(), gameApp.getDescription());
    }

    /** 에디터용. 아직 공개하지 않은 제목·설명을 보여 준다. */
    public GameAppDto(GameApp gameApp, GameVersion draft) {
        this(gameApp, draft.getTitle(), draft.getDescription());
    }

    private GameAppDto(GameApp gameApp, String title, String description) {
        this(
                gameApp.getId(),
                gameApp.getCreatedAt(),
                gameApp.getPublishedAt(),
                gameApp.getOwner().getId(),
                gameApp.getOwner().getName(),
                gameApp.isOfficial(),
                title,
                description,
                gameApp.getDimension(),
                gameApp.getStatus(),
                gameApp.getPublishedVersion(),
                gameApp.getMaxPlayers()
        );
    }
}
