package com.back.domain.word.word.controller;

import com.back.domain.word.word.dto.WordDto;
import com.back.domain.word.word.service.WordService;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 단어 검색 API. 회원이 단어와 뜻을 찾아보고, 찾은 단어를 단어장에 추가할 때 쓴다.
 */
@RestController
@RequestMapping("/api/v1/words")
@RequiredArgsConstructor
// 쿼리 파라미터에 붙인 검증(@NotBlank, @Min 등)은 클래스에 @Validated가 있어야 동작한다.
@Validated
@Tag(name = "ApiV1WordController", description = "API 단어 컨트롤러 (회원 전용)")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1WordController {
    private final WordService wordService;

    /**
     * 검색어가 이름에 들어 있는 단어를 찾는다. 검색어와 똑같은 단어가 맨 앞에 온다.
     * <p>
     * 이 메서드에는 @Transactional을 붙이지 않는다. 검색 중에 사전 API(외부 HTTP)를 부를 수 있는데,
     * 트랜잭션으로 묶으면 그 응답을 기다리는 동안 DB 연결을 붙잡기 때문이다.
     */
    @GetMapping
    @Operation(
            summary = "단어 검색",
            description = "검색어(kw)가 이름에 들어 있는 단어를 찾는다. 검색어와 같은 단어가 맨 앞. "
                    + "검색어가 사전에 있는 명사면 처음 찾는 단어도 결과에 나온다. 사전 장애 때는 DB에 있는 단어로만 검색한다(200-1)."
    )
    public RsData<PageDto<WordDto>> search(
            // 사전 API로 그대로 넘어가는 값이라 길이를 제한한다.
            @RequestParam @NotBlank @Size(max = 20) String kw,
            // 상한이 없으면 page × pageSize(건너뛸 개수)가 int 범위를 넘어 Spring Data JPA가 예외를 던지고 500이 난다.
            // (예: page=21474838, pageSize=100) 그 전에 400-1로 막는다. 1000쪽 × 100개면 10만 개라 실제로 모자라지 않다.
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        return new RsData<>(
                "200-1",
                "단어 검색 결과입니다.",
                new PageDto<>(
                        wordService.search(kw, page, pageSize)
                                .map(WordDto::new)
                )
        );
    }
}
