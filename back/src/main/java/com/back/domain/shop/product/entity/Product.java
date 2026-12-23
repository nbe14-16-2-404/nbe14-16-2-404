package com.back.domain.shop.product.entity;

import com.back.domain.play.game.entity.GameApp;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static lombok.AccessLevel.PROTECTED;

/**
 * 어의코인으로 사는 상품. 제작자가 자기 게임에 등록하는 게임 상품과, 운영자가 등록하는 플랫폼 상품이 있다.
 * <p>
 * 한 번 사면 계속 가지는 이용권만 판다. 여러 번 사는 소모성 상품은 없다. (back/docs/play.md)
 * <p>
 * 게임 FK 대신 gameAppId 숫자로 게임을 적는다. 플랫폼 상품에는 게임이 없는데, 그 자리를 null로 두면
 * 유니크 제약이 null끼리 같다고 보지 않아서 같은 코드의 플랫폼 상품이 여러 개 생길 수 있다.
 * 그래서 플랫폼 상품은 gameAppId를 0으로 적는다. (지갑의 PLATFORM_OWNER_ID와 같은 방식)
 */
@Entity
@Table(
        uniqueConstraints = @UniqueConstraint(
                name = Product.UK_GAME_APP_CODE,
                columnNames = {"game_app_id", "code"}
        )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Product extends BaseEntity {
    // 유니크 제약 이름. 운영 DB에서 제약을 찾거나 로그를 읽을 때 알아보기 쉽게 이름을 정해 둔다.
    public static final String UK_GAME_APP_CODE = "uk_product_game_app_code";

    // 플랫폼 상품의 gameAppId. 게임 id는 1부터라 겹치지 않는다.
    public static final long PLATFORM_GAME_APP_ID = 0;

    // 코드는 게임 스크립트가 상품을 부르는 이름이다. 예: market.prompt(player, "CHECKPOINT")
    // 대문자로 시작하고 대문자·숫자·_ 만 쓴다. 비밀키 이름과 같은 규칙이다.
    public static final String CODE_PATTERN = "[A-Z][A-Z0-9_]{0,39}";
    public static final int MAX_NAME_LENGTH = 50;

    public static final long MIN_PRICE = 1;
    // 가격 상한. 제작자 실수(0을 더 누름)로 터무니없는 가격이 등록되는 것을 막는다.
    public static final long MAX_PRICE = 1_000_000;

    @Column(nullable = false)
    private long gameAppId;

    @Column(nullable = false, length = 40)
    private String code;

    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    // 어의코인은 정수 단위라 long을 쓴다.
    @Column(nullable = false)
    private long price;

    private Product(long gameAppId, String code, String name, long price) {
        // 요청 값은 컨트롤러에서 먼저 검사한다. 여기서는 다른 경로로 잘못된 가격이 저장되는 것만 막는다.
        if (price < MIN_PRICE || price > MAX_PRICE)
            throw new IllegalArgumentException("가격은 %d~%d코인이어야 합니다.".formatted(MIN_PRICE, MAX_PRICE));

        this.gameAppId = gameAppId;
        this.code = code;
        this.name = name;
        this.price = price;
    }

    /** 게임 상품을 만든다. */
    public static Product ofGame(GameApp gameApp, String code, String name, long price) {
        return new Product(gameApp.getId(), code, name, price);
    }

    /** 플랫폼 상품을 만든다. */
    public static Product ofPlatform(String code, String name, long price) {
        return new Product(PLATFORM_GAME_APP_ID, code, name, price);
    }

    public boolean isPlatformProduct() {
        return gameAppId == PLATFORM_GAME_APP_ID;
    }
}
