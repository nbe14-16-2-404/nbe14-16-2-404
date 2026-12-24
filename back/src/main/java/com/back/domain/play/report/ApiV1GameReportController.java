package com.back.domain.play.report;

import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/game-apps/{id}/reports")
@RequiredArgsConstructor
@Tag(name = "ApiV1GameReportController", description = "API 게임 신고 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameReportController {
    private final GameReportService gameReportService;
    private final Rq rq;

    public record GameReportReqBody(
            @NotNull GameReportReason reason,
            @Schema(description = "자세한 내용. reason이 OTHER면 있어야 한다", nullable = true)
            @Size(max = GameReport.MAX_DETAIL_CHARS) String detail
    ) {
    }

    @PostMapping
    @Operation(summary = "게임 신고", description = "이미 신고한 게임이면 이유와 내용을 고친다. 공개 중이 아닌 게임(발행 전, 제작자가 내림, 비공개)은 404-1, 자기 게임은 403-8, "
            + "reason이 OTHER인데 detail이 비었으면 400-1")
    public RsData<Void> report(@PathVariable long id, @Valid @RequestBody GameReportReqBody reqBody) {
        gameReportService.report(rq.getActor(), id, reqBody.reason(), reqBody.detail());

        return new RsData<>("200-1", "신고를 접수했습니다.");
    }
}
