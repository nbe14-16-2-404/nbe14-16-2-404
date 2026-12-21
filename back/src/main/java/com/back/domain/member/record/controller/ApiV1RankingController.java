package com.back.domain.member.record.controller;

import com.back.domain.member.record.dto.RankingDto;
import com.back.domain.member.record.service.MemberRecordService;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/rankings")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1RankingController", description = "API 랭킹 컨트롤러 (회원 전용)")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1RankingController {
    private final MemberRecordService memberRecordService;

    @GetMapping
    @Operation(summary = "랭킹", description = "끝난 대전이 10판 이상인 회원만. 승률 높은 순, 같으면 승리 수 많은 순.")
    public RsData<PageDto<RankingDto>> getItems(
            // 상한이 없으면 page × pageSize(건너뛸 개수)가 int 범위를 넘어 Spring Data JPA가 예외를 던지고 500이 난다.
            // (예: page=21474838, pageSize=100) 그 전에 400-1로 막는다. 1000쪽 × 100개면 10만 개라 실제로 모자라지 않다. (WORD-65)
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>(
                "200-1",
                "랭킹입니다.",
                new PageDto<>(memberRecordService.findRankings(page, pageSize))
        );
    }
}
