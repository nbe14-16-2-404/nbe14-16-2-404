package com.back.domain.member.record.controller;

import com.back.domain.game.game.dto.GameDto;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.record.dto.MemberStatsDto;
import com.back.domain.member.record.service.MemberRecordService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members/me")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1MemberRecordController", description = "API 내 기록 컨트롤러 (회원 전용)")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1MemberRecordController {
    private final MemberRecordService memberRecordService;
    private final Rq rq;

    @GetMapping("/stats")
    @Operation(summary = "내 기록", description = "끝난 대전 기준. 순위(rank)는 10판 이상일 때만 나온다.")
    public RsData<MemberStatsDto> getStats() {
        Member actor = rq.getActor();

        return new RsData<>(
                "200-1",
                "내 기록입니다.",
                memberRecordService.findStats(actor.getId())
        );
    }

    @GetMapping("/games")
    @Transactional(readOnly = true)
    @Operation(summary = "내 대전 목록", description = "끝난 대전만, 최근에 끝난 순.")
    public RsData<PageDto<GameDto>> getGames(
            // 상한이 없으면 page × pageSize(건너뛸 개수)가 int 범위를 넘어 Spring Data JPA가 예외를 던지고 500이 난다.
            // (예: page=21474838, pageSize=100) 그 전에 400-1로 막는다. 1000쪽 × 100개면 10만 개라 실제로 모자라지 않다. (WORD-65)
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        Member actor = rq.getActor();

        return new RsData<>(
                "200-1",
                "내 대전 목록입니다.",
                new PageDto<>(
                        memberRecordService.findFinishedGames(actor.getId(), page, pageSize)
                                .map(GameDto::new)
                )
        );
    }
}
