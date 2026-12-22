package com.back.domain.play.game.entity;

import com.back.domain.member.member.entity.Member;
import com.back.global.exception.ServiceException;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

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

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private Member owner;

    @Column(nullable = false, length = 40)
    private String title;

    @Column(nullable = false, length = 500)
    private String description;

    /** 목록에 보여 주는 값. "3d" 또는 "2d" */
    @Column(nullable = false, length = 2)
    private String dimension;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GameAppStatus status;

    /** 지금 공개된 버전. 0이면 아직 발행 전 */
    @Column(nullable = false)
    private int publishedVersion;

    private LocalDateTime publishedAt;

    @Column(nullable = false)
    private int maxPlayers;

    /** 스크립트가 http.fetch로 부를 수 있는 도메인. 비어 있으면 외부 호출 불가 */
    @ElementCollection
    @CollectionTable(name = "game_allowed_host", joinColumns = @JoinColumn(name = "game_app_id"))
    @Column(name = "host", nullable = false)
    private List<String> allowedHosts = new ArrayList<>();

    public GameApp(Member owner, String title, String description, String dimension) {
        this.owner = owner;
        this.title = title;
        this.description = description;
        this.dimension = dimension;
        this.status = GameAppStatus.DRAFT;
        this.maxPlayers = DEFAULT_MAX_PLAYERS;
    }

    public void modify(String title, String description, List<String> allowedHosts) {
        this.title = title;
        this.description = description;
        this.allowedHosts.clear();
        this.allowedHosts.addAll(allowedHosts);
    }

    /** @return 새로 발행할 버전 번호 */
    public int publish(String dimension) {
        if (status == GameAppStatus.HIDDEN)
            throw new ServiceException("403-4", "운영자가 비공개로 바꾼 게임은 발행할 수 없습니다.");

        this.dimension = dimension;
        this.status = GameAppStatus.PUBLISHED;
        this.publishedAt = LocalDateTime.now();
        return ++publishedVersion;
    }

    public void hide() {
        this.status = GameAppStatus.HIDDEN;
    }

    /** 게임 주인인지 확인한다. 아니면 403-3. 운영자도 남의 게임을 고칠 수는 없다 (비공개 처리만 가능). */
    public void checkOwner(Member actor) {
        if (actor == null || owner.getId() != actor.getId())
            throw new ServiceException("403-3", "게임 주인만 할 수 있습니다.");
    }
}
