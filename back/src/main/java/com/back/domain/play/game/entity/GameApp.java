package com.back.domain.play.game.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.exception.ServiceException;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 회원이 만든 게임 하나. 맵과 스크립트는 {@link GameVersion}에 버전별로 따로 둔다.
 * (v1의 끝말잇기 대전 엔티티 Game과 이름이 겹치지 않게 GameApp이라고 부른다)
 */
@Entity
@Table(name = "game_app")
@Getter
@NoArgsConstructor(access = PROTECTED)
public class GameApp extends BaseEntity {
    public static final int DEFAULT_MAX_PLAYERS = 12;
    public static final int MAX_TITLE_CHARS = 40;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private Member owner;

    // 제목·설명·dimension은 공개된 버전의 값이다. 목록에서 버전까지 읽지 않으려고 여기에도 둔다. (발행 전에는 초안의 값)
    @Column(nullable = false, length = MAX_TITLE_CHARS)
    private String title;

    @Column(nullable = false, length = 500)
    private String description;

    /** 목록에 보여 주는 값. "3d" 또는 "2d" */
    @Column(nullable = false, length = 2)
    private String dimension;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GameAppStatus status;

    /** 마지막으로 발행한 버전. 공개를 내려도 그대로다. 0이면 아직 발행 전 */
    @Column(nullable = false)
    private int publishedVersion;

    /** 공개된 버전을 발행한 시각. 발행 전이거나 제작자가 공개를 내렸으면 null. 운영자가 비공개로 바꾸면 그대로 둔다 */
    private LocalDateTime publishedAt;

    @Column(nullable = false)
    private int maxPlayers;

    public GameApp(Member owner, String title, String description, String dimension) {
        this.owner = owner;
        this.title = title;
        this.description = description;
        this.dimension = dimension;
        this.status = GameAppStatus.DRAFT;
        this.maxPlayers = DEFAULT_MAX_PLAYERS;
    }

    /** 초안이 저장됐을 때 부른다. 한 번이라도 발행했으면 공개 정보이므로 다음 발행 때까지 바꾸지 않는다. */
    public void draftSaved(GameVersion draft) {
        if (publishedVersion == 0) copyInfo(draft);
    }

    /** @return 새로 발행할 버전 번호 */
    public int publish(GameVersion draft) {
        if (status == GameAppStatus.HIDDEN)
            throw new ServiceException("403-4", "운영자가 비공개로 바꾼 게임은 발행할 수 없습니다.");

        copyInfo(draft);
        this.status = GameAppStatus.PUBLISHED;
        this.publishedAt = LocalDateTime.now();
        return ++publishedVersion;
    }

    private void copyInfo(GameVersion version) {
        this.title = version.getTitle();
        this.description = version.getDescription();
        this.dimension = version.getDimension();
    }

    /** 제작자가 발행한 게임의 공개를 내렸는지. DB의 status 제약을 바꾸지 않으려고 상태를 새로 만들지 않고 DRAFT로 둔다. */
    public boolean isUnpublished() {
        return status == GameAppStatus.DRAFT && publishedVersion > 0;
    }

    /** 제작자가 공개를 내린다. 이미 내렸으면 그대로다. */
    public void unpublish() {
        checkOwnerCanChangePublic();
        this.status = GameAppStatus.DRAFT;
        this.publishedAt = null;
    }

    /**
     * 제작자가 내린 게임을 다시 공개한다. 이미 공개 중이면 그대로다.
     *
     * @param versionPublishedAt 마지막 공개 버전을 발행한 시각. 다시 공개했다고 목록 맨 앞으로 오지 않게 이 시각으로 되돌린다
     */
    public void republish(LocalDateTime versionPublishedAt) {
        checkOwnerCanChangePublic();
        if (status == GameAppStatus.PUBLISHED) return;
        this.status = GameAppStatus.PUBLISHED;
        this.publishedAt = versionPublishedAt;
    }

    private void checkOwnerCanChangePublic() {
        if (status == GameAppStatus.HIDDEN)
            throw new ServiceException("403-4", "운영자가 비공개로 바꾼 게임은 공개를 내리거나 다시 공개할 수 없습니다.");
        if (publishedVersion == 0)
            throw new ServiceException("400-1", "발행한 적이 없는 게임은 공개를 내리거나 다시 공개할 수 없습니다.");
    }

    /** 비공개를 푼다. 마지막 공개 버전이 다시 보인다. 발행 전이거나 제작자가 공개를 내린 채로 숨겨진 게임은 그 상태로 돌아간다. */
    public void unhide() {
        if (status != GameAppStatus.HIDDEN) return;
        this.status = publishedAt != null ? GameAppStatus.PUBLISHED : GameAppStatus.DRAFT;
    }

    /** 발행 전 게임만 지울 수 있다. 발행한 게임에는 플레이하는 사람과 기록이 있을 수 있다. */
    public void checkDeletable() {
        if (status != GameAppStatus.DRAFT || isUnpublished())
            throw new ServiceException("409-8", "발행했거나 비공개 처리된 게임은 삭제할 수 없습니다.");
    }

    /** 비공개로 바꾼다. 발행 전 게임은 원래 주인에게만 보이므로 숨길 것이 없다. */
    public void hide() {
        if (publishedVersion == 0)
            throw new ServiceException("400-1", "발행한 적이 없는 게임은 비공개로 바꿀 수 없습니다.");

        this.status = GameAppStatus.HIDDEN;
    }

    /** 공식 게임인지. 운영자가 만든 게임을 공식 게임으로 본다. */
    public boolean isOfficial() {
        return owner.isAdmin();
    }

    /** 게임 주인인지 확인한다. 아니면 403-3. 운영자도 남의 게임을 고칠 수는 없다 (비공개 처리만 가능). */
    public void checkOwner(Member actor) {
        if (actor == null || owner.getId() != actor.getId())
            throw new ServiceException("403-3", "게임 주인만 할 수 있습니다.");
    }
}
