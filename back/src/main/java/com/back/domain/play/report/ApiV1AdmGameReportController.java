package com.back.domain.play.report;

import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/adm/game-apps")
@RequiredArgsConstructor
@Tag(name = "ApiV1AdmGameReportController", description = "관리자용 API 게임 신고 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1AdmGameReportController {
    private final GameReportService gameReportService;

    @GetMapping("/reported")
    @Operation(summary = "신고된 게임 목록", description = "처리되지 않은 신고가 있는 게임. 최근에 신고된 순. 제작자가 공개를 내린 게임도 나온다.")
    public RsData<PageDto<ReportedGameDto>> getReportedItems(
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>("200-1", "신고된 게임 목록입니다.",
                new PageDto<>(gameReportService.findReportedGames(page, pageSize)));
    }

    @GetMapping("/{id}/reports")
    @Operation(summary = "게임의 신고 목록", description = "처리되지 않은 신고만. 최근에 신고한 순")
    public RsData<PageDto<GameReportDto>> getReports(
            @PathVariable long id,
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>("200-1", "게임의 신고 목록입니다.",
                new PageDto<>(gameReportService.findReports(id, page, pageSize)));
    }

    public record GameReportResolveReqBody(
            @Schema(description = "본 신고 중 가장 나중 것의 reportedAt. 그 뒤에 들어온 신고는 처리하지 않고 남긴다")
            @NotNull LocalDateTime seenUntil
    ) {
    }

    public record GameReportResolveResBody(
            @Schema(description = "그사이 새로 들어와 남은 신고 수") long remainingCount
    ) {
    }

    @PostMapping("/{id}/reports/resolve")
    @Operation(summary = "게임의 신고를 처리됨으로 넘기기", description = "게임은 그대로 두고 seenUntil까지의 신고만 처리한다. 게임을 비공개로 바꾸면 신고도 함께 처리되므로 부르지 않아도 된다.")
    public RsData<GameReportResolveResBody> resolveReports(
            @PathVariable long id,
            @Valid @RequestBody GameReportResolveReqBody reqBody
    ) {
        return new RsData<>("200-1", "신고를 처리했습니다.",
                new GameReportResolveResBody(gameReportService.resolve(id, reqBody.seenUntil())));
    }
}
