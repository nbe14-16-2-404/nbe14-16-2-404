package com.back.domain.word.word.config;

import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.BotWordPrefetcher;
import com.back.domain.word.word.service.DictionaryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 봇 단어 미리 받기를 켠다. 설정이 true일 때만 이 클래스 전체가 적용된다.
 */
@Configuration
@EnableScheduling // 이게 없으면 @Scheduled를 붙여도 실행되지 않는다
@ConditionalOnProperty(name = "custom.dictionary.prefetch.enabled", havingValue = "true")
public class BotWordPrefetchConfig {
    /** 10초마다 한 글자씩 봇 단어를 미리 받는 빈. */
    @Bean
    public BotWordPrefetcher botWordPrefetcher(WordRepository wordRepository, DictionaryService dictionaryService) {
        return new BotWordPrefetcher(wordRepository, dictionaryService);
    }
}
