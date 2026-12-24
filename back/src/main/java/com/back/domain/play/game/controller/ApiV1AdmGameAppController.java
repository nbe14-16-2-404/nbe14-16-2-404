package com.back.domain.play.game.controller;

import com.back.domain.play.game.dto.GameAppDto;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.service.GameAppService;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/adm/game-apps")
@RequiredArgsConstructor
@Tag(name = "ApiV1AdmGameAppController", description = "관리자용 API 회원 제작 게임 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1AdmGameAppController {
    private final GameAppService gameAppService;

    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "게임 목록", description = "hidden=false면 공개 중인 게임, true면 비공개 처리한 게임. 발행 전 게임과 제작자가 공개를 내린 게임은 나오지 않는다. 비공개 게임의 publishedAt이 null이면 제작자가 먼저 공개를 내린 것이라, 비공개를 풀어도 공개되지 않는다.")
    public RsData<PageDto<GameAppDto>> getItems(
            @RequestParam(defaultValue = "false") boolean hidden,
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        Page<GameApp> games = hidden
                ? gameAppService.findHiddenPage(page, pageSize)
                : gameAppService.findPublishedPage(page, pageSize);

        return new RsData<>("200-1", "게임 목록입니다.", new PageDto<>(games.map(GameAppDto::new)));
    }

    @GetMapping("/unpublished")
    @Transactional(readOnly = true)
    @Operation(summary = "제작자가 공개를 내린 게임 목록", description = "제작자가 언제든 다시 공개할 수 있다. 막으려면 비공개로 바꾼다.")
    public RsData<PageDto<GameAppDto>> getUnpublishedItems(
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>("200-1", "제작자가 공개를 내린 게임 목록입니다.",
                new PageDto<>(gameAppService.findUnpublishedPage(page, pageSize).map(GameAppDto::new)));
    }

    @PostMapping("/{id}/hide")
    @Transactional
    @Operation(summary = "게임 비공개 처리", description = "목록·상세에서 빠지고 다시 발행할 수 없다. 열려 있는 방도 닫힌다. 처리되지 않은 신고는 처리됨으로 바뀐다.")
    public RsData<GameAppDto> hide(@PathVariable long id) {
        return new RsData<>("200-1", "게임을 비공개로 바꿨습니다.", new GameAppDto(gameAppService.hide(id)));
    }

    @PostMapping("/{id}/unhide")
    @Transactional
    @Operation(summary = "게임 비공개 해제", description = "마지막으로 발행한 버전이 다시 공개된다. 제작자가 공개를 내려 둔 게임이면 공개되지 않고 내린 상태로 돌아간다.")
    public RsData<GameAppDto> unhide(@PathVariable long id) {
        return new RsData<>("200-1", "게임의 비공개를 풀었습니다.", new GameAppDto(gameAppService.unhide(id)));
    }
}
