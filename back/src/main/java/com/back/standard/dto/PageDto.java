package com.back.standard.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 페이징 응답 공용 DTO.
 * pageNumber는 클라이언트 기준으로 1부터 센다. (Spring Page는 0부터)
 * 사용 예: new PageDto<>(page.map(VocabularyDto::new))
 * <p>
 * 사용하는 컨트롤러 규칙:
 * 클라이언트의 page는 1부터이므로 PageRequest.of(page - 1, pageSize)로 넘긴다.
 * page가 0 이하이거나 pageSize가 0 이하이면 PageRequest에서 IllegalArgumentException(500)이 나므로,
 * 파라미터에 {@code @Min(1) int page}, {@code @Min(1) @Max(100) int pageSize}를 붙여 400으로 막는다.
 * (pageSize 상한이 없으면 아주 큰 요청이 그대로 DB까지 간다.)
 */
public record PageDto<T>(
        List<T> content,
        PageableDto pageable
) {
    public PageDto(Page<T> page) {
        this(
                page.getContent(),
                new PageableDto(
                        page.getNumber() + 1,
                        page.getSize(),
                        page.getTotalElements(),
                        page.getTotalPages()
                )
        );
    }

    public record PageableDto(
            int pageNumber,
            int pageSize,
            long totalElements,
            int totalPages
    ) {
    }
}
