package com.back.domain.shop.product.service;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.shop.inventory.repository.InventoryRepository;
import com.back.domain.shop.product.dto.ShopProductDto;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 상점 목록. 읽기만 한다. 상품 등록은 ProductService, 구매는 PurchaseService가 한다.
 */
@Service
@RequiredArgsConstructor
public class ShopService {
    private final ProductRepository productRepository;
    private final GameAppRepository gameAppRepository;
    private final InventoryRepository inventoryRepository;

    /**
     * 살 수 있는 상품 한 쪽. 플랫폼 상품과 공개된 게임의 상품이 나오고, 회원이 이미 샀는지와 자기 게임의 상품인지를 붙인다.
     * <p>
     * DTO를 여기서(트랜잭션 안에서) 만든다. 컨트롤러에서 만들면 open-in-view가 꺼져 있어 게임을 읽을 수 없다.
     *
     * @param page 1부터 센다.
     */
    @Transactional(readOnly = true)
    public Page<ShopProductDto> findPage(Member member, int page, int pageSize) {
        Page<Product> products = productRepository.findShopProducts(PageRequest.of(page - 1, pageSize));

        // 상품은 게임을 id로만 가리킨다 (Product.gameAppId). 게임과 보유 여부를 상품마다 조회하지 않게 한 번에 읽는다.
        Set<Long> gameAppIds = products.stream()
                .filter(product -> !product.isPlatformProduct())
                .map(Product::getGameAppId)
                .collect(Collectors.toSet());
        Map<Long, GameApp> gameApps = gameAppRepository.findAllById(gameAppIds).stream()
                .collect(Collectors.toMap(GameApp::getId, Function.identity()));

        List<Long> productIds = products.stream().map(Product::getId).toList();
        Set<Long> ownedIds = productIds.isEmpty()
                ? Set.of()
                : inventoryRepository.findOwnedProductIds(member.getId(), productIds);

        return products.map(product -> new ShopProductDto(
                product,
                // 플랫폼 상품의 gameAppId(0)는 게임 id와 겹치지 않아서 null이 나온다.
                gameApps.get(product.getGameAppId()),
                ownedIds.contains(product.getId()),
                member.getId()
        ));
    }
}
