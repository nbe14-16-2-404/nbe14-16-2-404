package com.back.domain.shop.inventory.controller;

import com.back.domain.shop.inventory.dto.InventoryItemDto;
import com.back.domain.shop.inventory.service.InventoryService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 인벤토리 API. 로그인한 회원 자신이 산 상품만 보여 주므로 회원 id를 받지 않는다.
 */
@RestController
@RequestMapping("/api/v1/inventory")
@RequiredArgsConstructor
@Tag(name = "ApiV1InventoryController", description = "API 인벤토리 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1InventoryController {
    private final InventoryService inventoryService;
    private final Rq rq;

    // 쪽을 나누지 않는다 (API 명세: 요청 값 없음). 상품은 한 번만 살 수 있어서 목록이 상품 수보다 길어지지 않는다.
    @GetMapping
    @Operation(
            summary = "내 인벤토리",
            description = "내가 산 상품을 최근에 산 순으로. 게임 상품은 gameAppId·gameTitle에 어느 게임 것인지 나오고, "
                    + "플랫폼 상품은 platform이 true이고 둘 다 null이다"
    )
    public RsData<List<InventoryItemDto>> getInventory() {
        return new RsData<>("200-1", "인벤토리입니다.", inventoryService.findItems(rq.getActor()));
    }
}
