package com.back.standard.dto;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * 페이징 응답 공용 DTO.
 * pageNumber는 클라이언트 기준으로 1부터 센다. (Spring Page는 0부터)
 * 사용 예: new PageDto<>(page.map(VocabularyDto::new))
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
