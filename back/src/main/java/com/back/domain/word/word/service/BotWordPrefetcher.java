package com.back.domain.word.word.service;

import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import com.back.standard.util.DueumRule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 봇이 자주 이을 글자의 단어를 사전에서 미리 받아 둔다.
 */
// @Component를 붙이지 않는다. 운영에서만 켜지도록 BotWordPrefetchConfig가 빈으로 등록한다.
@Slf4j
@RequiredArgsConstructor
public class BotWordPrefetcher {
    // 서버를 한 번 켤 때 미리 받을 최대 글자 수. 글자마다 사전을 최대 5번 부르므로 500번까지 쓴다.
    static final int MAX_CHARS = 100;

    private final WordRepository wordRepository;
    private final DictionaryService dictionaryService;

    // 앞으로 받을 글자들. 첫 실행 때 만들기 전에는 null이다
    private Queue<Character> remainingChars;

    /**
     * 다음 글자 하나의 단어를 사전에서 받아 저장한다. 받을 글자가 없으면 아무것도 하지 않는다.
     */
    // 서버 시작을 늦추지 않게 1분 뒤에 시작하고, 사전에 요청이 몰리지 않게 10초씩 쉰다.
    // @Transactional을 붙이지 않는다. 사전 응답을 기다리는 동안 DB 연결(운영은 5개뿐) 을 붙잡게 된다.
    @Scheduled(initialDelay = 60, fixedDelay = 10, timeUnit = TimeUnit.SECONDS)
    public void prefetchNext() {
        if (remainingChars == null) {
            remainingChars = new ArrayDeque<>(findCharsToPrefetch());
            log.info("봇 단어를 미리 받을 글자: {}개", remainingChars.size());
        }

        // poll은 맨 앞 글자를 꺼내면서 목록에서 지운다. 비어 있으면 null을 돌려준다
        Character firstChar = remainingChars.poll();
        if (firstChar == null) return;

        try {
            // 돌려주는 단어는 쓰지 않는다. 이 메서드가 받은 단어를 DB에 저장하는 것이 목적이다
            dictionaryService.findNounsStartingWith(firstChar);
        } catch (ServiceException e) {
            // 이미 꺼낸 글자라 다시 시도하지 않고, 다음 실행에서 다음 글자를 받는다
            log.warn("봇 단어를 미리 받지 못했습니다. (글자={})", firstChar);
        }
    }

    /** 미리 받을 글자를 자주 나온 순으로 고른다. 이미 단어가 충분한 글자는 뺀다. */
    List<Character> findCharsToPrefetch() {
        // 목록에 있는지 여러 번 확인하므로, List 보다 찾기가 빠른 Set에 담는다
        Set<String> enoughChars = new HashSet<>(
                wordRepository.findFirstCharsWithEnoughWords(StdictDictionaryService.ENOUGH_CANDIDATES));

        return wordRepository.findLastCharsOrderByFrequency().stream()
                // 력 -> 력, 역. 글자 하나가 여러 개로 늘어날 수 있어서 map이 아니라 flatMap 을 쓴다
                .flatMap(lastChar -> DueumRule.allowedFirstChars(lastChar.charAt(0)).stream())
                .distinct()
                // Set에는 String이 들어 있어서 Character 를 String으로 바꿔 비교한다
                .filter(firstChar -> !enoughChars.contains(String.valueOf(firstChar)))
                // 충분한 글자를 뺀 뒤에 자른다. 먼저 자르면 받을 글자가 100개보다 적게 남을 수 있다
                .limit(MAX_CHARS)
                .toList();
    }
}
