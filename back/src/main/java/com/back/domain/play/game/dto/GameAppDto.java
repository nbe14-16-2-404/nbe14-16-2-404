package com.back.domain.play.game.dto;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.entity.GameAppStatus;
import com.back.domain.play.game.entity.GameVersion;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/** 목록·상세에 쓰는 게임 정보. 맵과 스크립트는 넣지 않는다. (스크립트는 서버 규칙이라 주인만 본다) */
public record GameAppDto(
        long id,
        LocalDateTime createdAt,
        @Schema(description = "마지막으로 발행한 시각. 발행 전이면 null") LocalDateTime publishedAt,
        long ownerId,
        String ownerName,
        @Schema(description = "운영자가 만든 공식 게임인지") boolean official,
        String title,
        String description,
        @Schema(description = "2d 또는 3d") String dimension,
        @Schema(description = "DRAFT 발행 전, PUBLISHED 공개, HIDDEN 운영자가 비공개 처리") GameAppStatus status,
        @Schema(description = "지금 공개된 버전. 발행 전이면 0") int publishedVersion,
        @Schema(description = "한 방에 들어갈 수 있는 사람 수") int maxPlayers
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
