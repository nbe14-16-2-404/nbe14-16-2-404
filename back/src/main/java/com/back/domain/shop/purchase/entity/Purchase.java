package com.back.domain.shop.purchase.entity;

import com.back.domain.member.member.entity.Member;
import com.back.domain.shop.product.entity.Product;
import com.back.global.jpa.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

/**
 * 구매 한 건. 회원이 상품을 가지고 있다는 증거이기도 하다.
 * <p>
 * 평소에는 구매자 지갑 잠금이 중복 구매를 막는다. 유니크 제약은 잠금을 빠뜨린 코드가 생겨도 DB가 막게 하는 안전장치다.
 */
@Entity
@Table(
        uniqueConstraints = {
                // 키는 브라우저가 만든 값이라 회원끼리 겹칠 수 있다. 그래서 구매자와 묶어서 유니크로 둔다.
                @UniqueConstraint(name = "uk_purchase_buyer_key", columnNames = {"buyer_id", "idempotency_key"}),
                // 상품은 한 번 사면 계속 가지는 이용권이라 두 번 살 수 없다 (Product 주석).
                @UniqueConstraint(name = "uk_purchase_buyer_product", columnNames = {"buyer_id", "product_id"})
        }
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class Purchase extends BaseEntity {
    public static final int MAX_KEY_LENGTH = 64;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "buyer_id")
    private Member buyer;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "product_id")
    private Product product;

    // 산 시점의 가격. 나중에 상품 가격이 바뀌어도 구매 기록은 바뀌지 않아야 한다.
    @Column(nullable = false)
    private long price;

    // 같은 요청을 구별하는 값. 재전송된 요청은 같은 키를 보낸다.
    @Column(nullable = false, length = MAX_KEY_LENGTH)
    private String idempotencyKey;

    /** 구매를 만든다. 가격은 지금 상품 가격을 옮겨 적는다. */
    public Purchase(Member buyer, Product product, String idempotencyKey) {
        this.buyer = buyer;
        this.product = product;
        this.price = product.getPrice();
        this.idempotencyKey = idempotencyKey;
    }
}
