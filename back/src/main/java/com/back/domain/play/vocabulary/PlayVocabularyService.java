package com.back.domain.play.vocabulary;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.common.MinuteLimiter;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.service.WordService;
import com.back.global.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** 스크립트의 player.saveToVocabulary를 v1 단어장에 저장한다. */
@Service
@Slf4j
@RequiredArgsConstructor
public class PlayVocabularyService {
    /** 처음 보는 단어는 사전 API를 부른다. 게임 하나가 플랫폼 키의 하루 한도를 다 쓰지 못하게 막는다. */
    static final int MAX_SAVES_PER_MINUTE = 60;
    /** 운영 DB 연결이 5개뿐이라, 저장이 몰려도 다른 API가 쓸 연결을 남긴다. */
    private static final int THREADS = 2;

    private final MemberService memberService;
    private final WordService wordService;
    private final VocabularyService vocabularyService;
    private final MinuteLimiter limiter = new MinuteLimiter(MAX_SAVES_PER_MINUTE);
    private final ExecutorService executor = Executors.newFixedThreadPool(THREADS, Thread.ofVirtual().factory());

    /**
     * 다른 스레드에서 저장하고 결과를 done으로 넘긴다. done은 방 루프로 다시 넘겨야 한다. 예외는 던지지 않는다.
     *
     * @param memberId 플레이어의 회원 번호. 게스트면 null
     * @param done     저장했거나 이미 단어장에 있으면 null, 아니면 실패 이유
     */
    public void save(long gameId, Long memberId, String word, Consumer<String> done) {
        executor.execute(() -> done.accept(trySave(gameId, memberId, word)));
    }

    String trySave(long gameId, Long memberId, String name) {
        if (memberId == null) return "로그인한 플레이어만 단어장에 저장할 수 있습니다";
        if (!limiter.tryAcquire(gameId)) return "단어장 저장 한도 초과 (게임당 분당 " + MAX_SAVES_PER_MINUTE + "회)";

        try {
            // 트랜잭션으로 묶지 않는다. 사전 조회는 외부 HTTP라 기다리는 동안 DB 연결을 붙잡게 된다.
            Member member = memberService.findById(memberId).orElse(null);
            if (member == null) return "회원을 찾을 수 없습니다";

            Word word = wordService.findNoun(name.strip()).orElse(null);
            if (word == null) return "사전에 없는 단어이거나 명사가 아닙니다";

            vocabularyService.add(member, word.getId());
            return null;
        } catch (ServiceException e) {
            // 이미 있는 단어는 실패가 아니다. 같은 단어를 또 맞혀도 단어장에 있으면 된다.
            if ("409-2".equals(e.getRsData().resultCode())) return null;
            return e.getRsData().msg();
        } catch (RuntimeException e) {
            log.warn("게임 {}의 단어장 저장 실패", gameId, e);
            return "단어장에 저장하지 못했습니다";
        }
    }

    @PreDestroy
    void shutdown() {
        executor.close();
    }
}
