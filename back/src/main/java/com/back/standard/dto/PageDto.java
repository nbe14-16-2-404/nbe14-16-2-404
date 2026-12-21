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
 * 파라미터에 {@code @Min(1) @Max(PageDto.MAX_PAGE) int page}, {@code @Min(1) @Max(100) int pageSize}를 붙여 400으로 막는다.
 * (pageSize 상한이 없으면 아주 큰 요청이 그대로 DB까지 간다. page 상한이 필요한 이유는 {@link #MAX_PAGE} 참고)
 */
public record PageDto<T>(
        List<T> content,
        PageableDto pageable
) {
    /**
     * 목록 API가 받는 쪽 번호(page)의 상한. 모든 목록 API가 이 값 하나를 쓴다. (WORD-65)
     * 상한이 없으면 page × pageSize(건너뛸 개수)가 int 범위를 넘어 Spring Data JPA가 예외를 던지고 500이 난다.
     * (예: page=21474838, pageSize=100) 그 전에 400-1로 막는다. 1000쪽 × 최대 100개면 10만 개라 실제로 모자라지 않다.
     * <p>
     * 어노테이션 값({@code @Max(PageDto.MAX_PAGE)})으로 쓰므로, 계산하거나 설정에서 읽지 않고 리터럴 상수로 둔다.
     */
    public static final int MAX_PAGE = 1000;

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
