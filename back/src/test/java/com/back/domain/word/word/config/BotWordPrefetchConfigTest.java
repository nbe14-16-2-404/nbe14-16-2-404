package com.back.domain.word.word.config;

import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.BotWordPrefetcher;
import com.back.domain.word.word.service.DictionaryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;


import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 설정값에 따라 봇 단어 미리 받기가 켜지고 꺼지는지 확인한다.
 */
class BotWordPrefetchConfigTest {
    // 서버 전체가 아니라 필요한 빈만 든 작은 스프링을 띄운다. 설정값을 바꿔 가며 빠르게 확인할 수 있다
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(WordRepository.class, () -> mock(WordRepository.class))
            .withBean(DictionaryService.class, () -> mock(DictionaryService.class))
            .withUserConfiguration(BotWordPrefetchConfig.class);

    @Test
    @DisplayName("설정이 true면 미리 받기를 켠다.")
    void t1() {
        runner.withPropertyValues("custom.dictionary.prefetch.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(BotWordPrefetcher.class));
    }

    @Test
    @DisplayName("설정이 false면 미리 받기를 켜지 않는다.")
    void t2() {
        runner.withPropertyValues("custom.dictionary.prefetch.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(BotWordPrefetcher.class));
    }
}
