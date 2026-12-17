package com.back.standard.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
public class PageDtoTest {
    // 실제 API 응답에 쓰는 Spring의 매퍼. 전역 Jackson 설정이 바뀌어도 그대로 반영된다.
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("Spring Page(0부터)를 PageDto(1부터)로 변환한다")
    void t1() {
        // 전체 45개 중 두 번째 페이지(0부터 1), 페이지 크기 20
        Page<String> page = new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 20), 45);

        PageDto<String> pageDto = new PageDto<>(page);

        assertThat(pageDto.content()).containsExactly("a", "b");
        assertThat(pageDto.pageable().pageNumber()).isEqualTo(2);
        assertThat(pageDto.pageable().pageSize()).isEqualTo(20);
        assertThat(pageDto.pageable().totalElements()).isEqualTo(45);
        assertThat(pageDto.pageable().totalPages()).isEqualTo(3);
    }

    @Test
    @DisplayName("빈 페이지도 변환한다")
    void t2() {
        Page<String> page = new PageImpl<>(List.of(), PageRequest.of(0, 20), 0);

        PageDto<String> pageDto = new PageDto<>(page);

        assertThat(pageDto.content()).isEmpty();
        assertThat(pageDto.pageable().pageNumber()).isEqualTo(1);
        assertThat(pageDto.pageable().totalElements()).isEqualTo(0);
        assertThat(pageDto.pageable().totalPages()).isEqualTo(0);
    }

    @Test
    @DisplayName("JSON 키가 API 명세(content, pageable.*)와 같다")
    void t3() {
        Page<String> page = new PageImpl<>(List.of("a"), PageRequest.of(0, 20), 1);

        JsonNode json = objectMapper.valueToTree(new PageDto<>(page));

        assertThat(json.get("content").get(0).asString()).isEqualTo("a");
        assertThat(json.get("pageable").get("pageNumber").asInt()).isEqualTo(1);
        assertThat(json.get("pageable").get("pageSize").asInt()).isEqualTo(20);
        assertThat(json.get("pageable").get("totalElements").asLong()).isEqualTo(1);
        assertThat(json.get("pageable").get("totalPages").asInt()).isEqualTo(1);
    }
}
