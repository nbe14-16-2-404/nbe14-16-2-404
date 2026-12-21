package com.back.domain.word.word.config;

import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.FakeDictionaryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 사전 API 키가 없는 환경에서 가짜 사전이 주입되는지 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
// 개발자 PC의 .env에 키가 들어 있어도 이 테스트는 "키 없음" 상황을 검사하도록 값을 비운다.
@TestPropertySource(properties = "custom.dictionary.apiKey=")
public class DictionaryConfigTest {
    @Autowired
    private DictionaryService dictionaryService;

    @Test
    @DisplayName("사전 API 키가 없으면 FakeDictionaryService가 주입된다.")
    void t1() {
        assertThat(dictionaryService).isInstanceOf(FakeDictionaryService.class);
    }
}
