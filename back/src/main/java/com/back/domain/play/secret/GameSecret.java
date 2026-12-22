package com.back.domain.play.secret;

import com.back.domain.play.game.entity.GameApp;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/** 게임이 외부 API를 부를 때 쓰는 비밀키. 값은 암호문만 저장한다. */
@Entity
@Table(
        name = "game_secret",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_game_secret_game_app_name",
                columnNames = {"game_app_id", "name"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class GameSecret extends BaseEntity {
    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "game_app_id")
    private GameApp gameApp;

    @Column(nullable = false, length = 40)
    private String name;

    // 500자(한글이면 1,500바이트)를 암호화해 base64로 적으면 최대 약 2,040자
    @Column(nullable = false, length = 2500)
    private String encryptedValue;

    public GameSecret(GameApp gameApp, String name, String encryptedValue) {
        this.gameApp = gameApp;
        this.name = name;
        this.encryptedValue = encryptedValue;
    }

    public void modifyEncryptedValue(String encryptedValue) {
        this.encryptedValue = encryptedValue;
    }
}
