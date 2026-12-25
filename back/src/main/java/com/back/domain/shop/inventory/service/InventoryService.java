package com.back.domain.shop.inventory.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.shop.inventory.dto.InventoryItemDto;
import com.back.domain.shop.inventory.repository.InventoryRepository;
import com.back.domain.shop.purchase.entity.Purchase;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 인벤토리(내가 산 상품) 조회. 읽기만 한다.
 * <p>
 * 구매 한 건이 곧 "이 상품을 가지고 있다"는 기록이라(Purchase 주석), 따로 보유 테이블을 두지 않고 구매를 읽는다.
 */
@Service
@RequiredArgsConstructor
public class InventoryService {
    private final InventoryRepository inventoryRepository;
    private final GameAppRepository gameAppRepository;

    /**
     * 회원이 산 상품을 최근에 산 순으로 돌려준다.
     * <p>
     * DTO를 여기서(트랜잭션 안에서) 만든다. 컨트롤러에서 만들면 open-in-view가 꺼져 있어 상품·게임을 읽을 수 없다.
     */
    @Transactional(readOnly = true)
    public List<InventoryItemDto> findItems(Member member) {
        List<Purchase> purchases = inventoryRepository.findByBuyerIdWithProduct(member.getId());

        // 상품은 게임을 id로만 가리킨다 (Product.gameAppId). 게임 제목을 구매마다 조회하지 않게 한 번에 읽는다.
        Set<Long> gameAppIds = purchases.stream()
                .map(Purchase::getProduct)
                .filter(product -> !product.isPlatformProduct())
                .map(product -> product.getGameAppId())
                .collect(Collectors.toSet());
        Map<Long, GameApp> gameApps = gameAppRepository.findAllById(gameAppIds).stream()
                .collect(Collectors.toMap(GameApp::getId, Function.identity()));

        return purchases.stream()
                // 플랫폼 상품의 gameAppId(0)는 게임 id와 겹치지 않아서 null이 나온다.
                .map(purchase -> new InventoryItemDto(purchase, gameApps.get(purchase.getProduct().getGameAppId())))
                .toList();
    }
}
