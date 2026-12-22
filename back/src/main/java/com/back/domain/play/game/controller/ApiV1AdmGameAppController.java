package com.back.domain.play.game.controller;

import com.back.domain.play.game.dto.GameAppDto;
import com.back.domain.play.game.service.GameAppService;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/adm/game-apps")
@RequiredArgsConstructor
@Tag(name = "ApiV1AdmGameAppController", description = "관리자용 API 회원 제작 게임 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1AdmGameAppController {
    private final GameAppService gameAppService;

    @PostMapping("/{id}/hide")
    @Transactional
    @Operation(summary = "게임 비공개 처리", description = "목록·상세에서 빠지고 다시 발행할 수 없다.")
    public RsData<GameAppDto> hide(@PathVariable long id) {
        return new RsData<>("200-1", "게임을 비공개로 바꿨습니다.", new GameAppDto(gameAppService.hide(id)));
    }
}
