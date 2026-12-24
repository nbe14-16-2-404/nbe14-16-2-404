package com.back.domain.play.vocabulary;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.common.MinuteLimiter;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.service.WordService;
import com.back.global.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 스크립트의 player.saveToVocabulary를 v1 단어장에 저장하고, korean.isNoun으로 사전에 있는 명사인지 확인하고,
 * korean.randomNoun으로 조건에 맞는 명사를 하나 고른다.
 * 모두 DB에 저장된 단어를 먼저 보고, 없을 때만 플랫폼 키로 사전 API를 부른다. 하루 한도(budget)도 함께 쓴다.
 * <p>
 * 저장은 게임마다 줄을 따로 세워 한 번에 하나씩 한다. 사전이 느려도 한 게임이 다른 게임의 저장을 막지 못하고, 부른 순서도 지켜진다.
 */
@Service
@Slf4j
public class PlayVocabularyService {
    static final int MAX_SAVES_PER_MINUTE = 60;
    /** korean 사전 조회(isNoun, randomNoun)를 합쳐 센다. 기획서 4-1의 "korean 사전 조회, 게임당 분당 60회" */
    static final int MAX_NOUN_CHECKS_PER_MINUTE = 60;
    private static final String KOREAN_LIMIT = "사전 조회 한도 초과 (게임당 분당 " + MAX_NOUN_CHECKS_PER_MINUTE + "회)";
    /** 운영 DB 연결이 5개뿐이라, 저장이 몰려도 다른 API가 쓸 연결을 남긴다. 사전 응답을 기다리는 동안은 자리를 잡지 않는다. */
    private static final int DB_PERMITS = 2;
    /**
     * 사전 조회(wordService.findNoun)를 동시에 하는 수. 조회 안에서도 DB를 읽고 저장하므로 withDb 와 합쳐도 연결이 남게 한다.
     * 사전 응답을 기다리는 동안 DB 연결을 잡지는 않으므로 withDb 로 감싸지 않고 따로 센다.
     */
    private static final int DICTIONARY_PERMITS = 2;
    /** 사전 조회 자리를 기다리는 최대 시간. 사전 한 번이 걸리는 최대 시간(연결 2초 + 응답 3초)과 같다 */
    private static final long DICTIONARY_WAIT_MS = 5000;
    /** 서버를 내릴 때 밀린 저장을 기다리는 시간. 배포 환경이 강제로 끄기 전에 끝나야 한다. */
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(10);
    private static final String FAILED = "단어장에 저장하지 못했습니다";
    private static final String CHECK_FAILED = "사전을 확인하지 못했습니다";
    /** DB에 이만큼 있으면 사전을 부르지 않고 그 안에서 고른다. 사전이 고장 났을 때 DB로만 답하는 기준(StdictDictionaryService.FALLBACK_CANDIDATES)과 같다 */
    private static final int ENOUGH_SAVED_NOUNS = 10;
    private static final String DICTIONARY_BUSY = "사전 확인이 밀려 있습니다. 잠시 후 다시 시도해 주세요.";

    private final MemberService memberService;
    private final WordService wordService;
    private final VocabularyService vocabularyService;
    private final DictionaryBudget budget;
    private final MinuteLimiter limiter = new MinuteLimiter(MAX_SAVES_PER_MINUTE);
    /** 저장 한도와 따로 센다. 한쪽을 많이 써도 다른 쪽이 막히지 않는다 */
    private final MinuteLimiter nounLimiter = new MinuteLimiter(MAX_NOUN_CHECKS_PER_MINUTE);
    private final Semaphore db = new Semaphore(DB_PERMITS);
    private final Semaphore dictionary = new Semaphore(DICTIONARY_PERMITS);
    /** 단어 → 지금 사전에 묻고 있는 조회. 같은 새 단어를 동시에 물어도 사전은 한 번만 부르고 결과를 나눠 받는다 */
    private final Map<String, CompletableFuture<Lookup>> askingByWord = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /** 게임 번호 → 그 게임의 줄 맨 끝 작업. 줄이 비면 지운다 */
    private final Map<Long, CompletableFuture<String>> lastByGame = new ConcurrentHashMap<>();
    private volatile boolean closing;
    /** 테스트에서 줄일 수 있게 필드로 둔다 */
    volatile long dictionaryWaitMs = DICTIONARY_WAIT_MS;

    public PlayVocabularyService(MemberService memberService, WordService wordService, VocabularyService vocabularyService,
                                 @Value("${custom.dictionary.playCallsPerDay}") int dictionaryCallsPerDay) {
        this.memberService = memberService;
        this.wordService = wordService;
        this.vocabularyService = vocabularyService;
        this.budget = new DictionaryBudget(dictionaryCallsPerDay);
    }

    /**
     * 다른 스레드에서 저장하고 결과를 done으로 넘긴다. 바로 거절할 때는 이 스레드에서 done을 부른다.
     * done은 방 루프로 다시 넘겨야 한다. 예외는 던지지 않는다.
     *
     * @param memberId 플레이어의 회원 번호. 게스트면 null
     * @param done     저장했거나 이미 단어장에 있으면 null, 아니면 실패 이유
     */
    public void save(long gameId, Long memberId, String word, Consumer<String> done) {
        // 기다릴 필요가 없는 거절은 줄을 세우지 않는다.
        String rejected = reject(gameId, memberId);
        if (rejected != null) {
            done.accept(rejected);
            return;
        }

        CompletableFuture<String> saving = lastByGame.compute(gameId, (id, last) ->
                (last == null ? CompletableFuture.<String>completedFuture(null) : last)
                        .handleAsync((ignoredResult, ignoredError) -> trySave(gameId, memberId, word), executor)
                        // 서버를 내리는 중이라 실행하지 못한 작업은 error로 온다. 결과를 알린 뒤에 다음 저장을 시작한다.
                        .whenComplete((reason, error) -> done.accept(error == null ? reason : FAILED)));
        saving.whenComplete((reason, error) -> lastByGame.remove(gameId, saving));
    }

    private String reject(long gameId, Long memberId) {
        if (memberId == null) return "로그인한 플레이어만 단어장에 저장할 수 있습니다";
        if (closing) return FAILED;
        if (!limiter.tryAcquire(gameId)) return "단어장 저장 한도 초과 (게임당 분당 " + MAX_SAVES_PER_MINUTE + "회)";
        return null;
    }

    private String trySave(long gameId, long memberId, String rawName) {
        String name = rawName.strip();
        try {
            // 트랜잭션으로 묶지 않는다. 사전 조회는 외부 HTTP라 기다리는 동안 DB 연결을 붙잡게 된다.
            Member member = withDb(() -> memberService.findById(memberId).orElse(null));
            if (member == null) return "회원을 찾을 수 없습니다";

            Lookup lookup = lookup(name);
            if (lookup.overDailyLimit()) return "오늘은 처음 나온 단어를 더 저장할 수 없습니다";
            Word word = lookup.word();
            if (word == null) return "사전에 없는 단어이거나 명사가 아닙니다";

            long wordId = word.getId();
            withDb(() -> vocabularyService.add(member, wordId));
            return null;
        } catch (ServiceException e) {
            // 이미 있는 단어는 실패가 아니다. 같은 단어를 또 맞혀도 단어장에 있으면 된다.
            if ("409-2".equals(e.getRsData().resultCode())) return null;
            return e.getRsData().msg();
        } catch (RuntimeException e) {
            log.warn("게임 {}의 단어장 저장 실패", gameId, e);
            return FAILED;
        }
    }

    /**
     * 사전에 있는 명사인지 다른 스레드에서 확인하고 결과를 done으로 넘긴다. 바로 거절할 때는 이 스레드에서 done을 부른다.
     * done은 방 루프로 다시 넘겨야 한다. 예외는 던지지 않는다.
     * <p>
     * 저장과 달리 결과가 순서에 기대지 않으므로 게임마다 줄을 세우지 않는다. 방마다 기다리는 확인 수는 방이 막는다.
     */
    public void checkNoun(long gameId, String word, Consumer<NounCheck> done) {
        if (closing) {
            done.accept(NounCheck.failed(CHECK_FAILED));
            return;
        }
        // 스크립트가 부른 횟수로 센다. DB에 있어 사전을 부르지 않은 확인도 센다
        if (!nounLimiter.tryAcquire(gameId)) {
            done.accept(NounCheck.failed(KOREAN_LIMIT));
            return;
        }
        String name = word.strip();
        // 두 글자 이상의 한글이 아니면 DB와 사전을 볼 필요가 없다
        if (!WordService.canBeNoun(name)) {
            done.accept(NounCheck.of(false));
            return;
        }
        try {
            executor.execute(() -> done.accept(tryCheckNoun(gameId, name)));
        } catch (RejectedExecutionException e) {
            // 서버를 내리는 중
            done.accept(NounCheck.failed(CHECK_FAILED));
        }
    }

    private NounCheck tryCheckNoun(long gameId, String name) {
        try {
            Lookup lookup = lookup(name);
            if (lookup.overDailyLimit()) return NounCheck.failed("오늘은 처음 나온 단어를 더 확인할 수 없습니다");
            return NounCheck.of(lookup.word() != null);
        } catch (ServiceException e) {
            // 사전 장애(503-1). "사전에 없다"와 구분해야 스크립트가 멀쩡한 단어를 틀렸다고 하지 않는다
            return NounCheck.failed(e.getRsData().msg());
        } catch (RuntimeException e) {
            log.warn("게임 {}의 사전 확인 실패", gameId, e);
            return NounCheck.failed(CHECK_FAILED);
        }
    }

    /**
     * firstChar로 시작하는 명사 중 하나를 다른 스레드에서 무작위로 골라 done으로 넘긴다. 바로 거절할 때는 이 스레드에서 done을 부른다.
     * done은 방 루프로 다시 넘겨야 한다. 예외는 던지지 않는다.
     * <p>
     * v1 봇(BotWordSelector)처럼 두 글자 이상의 한글만 고른다. 이미 쓴 단어인지는 스크립트가 거른다.
     *
     * @param maxLength 이 글자 수보다 긴 단어는 고르지 않는다
     */
    public void randomNoun(long gameId, char firstChar, int maxLength, Consumer<RandomNoun> done) {
        if (closing) {
            done.accept(RandomNoun.failed(CHECK_FAILED));
            return;
        }
        if (!nounLimiter.tryAcquire(gameId)) {
            done.accept(RandomNoun.failed(KOREAN_LIMIT));
            return;
        }
        try {
            executor.execute(() -> done.accept(tryRandomNoun(gameId, firstChar, maxLength)));
        } catch (RejectedExecutionException e) {
            // 서버를 내리는 중
            done.accept(RandomNoun.failed(CHECK_FAILED));
        }
    }

    private RandomNoun tryRandomNoun(long gameId, char firstChar, int maxLength) {
        try {
            List<String> saved = withDb(() -> wordService.findSavedNounNamesStartingWith(firstChar));
            List<String> names = fitting(saved, maxLength);
            // DB에 단어가 넉넉하고 조건에 맞는 것이 있으면 사전 자리와 하루 한도를 쓰지 않는다.
            // 봇은 차례마다 부르므로 매번 한도를 세면 모든 게임이 함께 쓰는 하루 한도가 금방 바닥난다.
            // 넉넉한지는 maxLength로 거르기 전 개수로 본다. 거른 뒤 개수로 보면 좁은 조건에서 매번 한도를 쓴다.
            // 거른 뒤 하나도 없으면 사전에 맞는 단어가 있을 수 있으므로 사전을 본다.
            if (saved.size() >= ENOUGH_SAVED_NOUNS && !names.isEmpty()) return pick(names);

            String failure = null;
            if (!acquireDictionary()) {
                failure = DICTIONARY_BUSY;
            } else {
                try {
                    if (!budget.tryCall()) failure = "오늘은 사전에서 단어를 더 고를 수 없습니다";
                    else names = fitting(wordService.findNounsStartingWith(firstChar).stream().map(DictionaryEntry::name).toList(), maxLength);
                } catch (ServiceException e) {
                    // 사전 장애(503-1). 고를 단어가 없는 것(null)과 구분한다
                    failure = e.getRsData().msg();
                } catch (RuntimeException e) {
                    log.warn("게임 {}의 사전 단어 고르기 실패", gameId, e);
                    failure = CHECK_FAILED;
                } finally {
                    dictionary.release();
                }
            }
            // 사전에서 받지 못해도 DB에 고를 단어가 있으면 그 안에서 고른다. 끝말잇기 봇이 이을 단어가 있는데 시간 초과로 지지 않게 한다
            if (failure != null && names.isEmpty()) return RandomNoun.failed(failure);
            return pick(names);
        } catch (RuntimeException e) {
            log.warn("게임 {}의 사전 단어 고르기 실패", gameId, e);
            return RandomNoun.failed(CHECK_FAILED);
        }
    }

    /** 항상 첫 후보를 내면 매번 같은 판이 되므로 무작위로 고른다. 없으면 null */
    private static RandomNoun pick(List<String> names) {
        if (names.isEmpty()) return RandomNoun.of(null);
        return RandomNoun.of(names.get(ThreadLocalRandom.current().nextInt(names.size())));
    }

    private static List<String> fitting(List<String> names, int maxLength) {
        return names.stream().filter(name -> name.length() <= maxLength).distinct().toList();
    }

    /**
     * DB에 저장된 단어를 먼저 보고, 없을 때만 사전 API를 부른다. 사전에 없던 단어는 한동안 다시 묻지 않는다.
     * 사전 장애면 ServiceException(503-1)이 그대로 나간다.
     *
     * @param name 앞뒤 공백을 지운 단어
     */
    private Lookup lookup(String name) {
        if (!WordService.canBeNoun(name)) return Lookup.NOT_FOUND;
        Word word = withDb(() -> wordService.findSaved(name).orElse(null));
        if (word != null) return new Lookup(word, false);
        if (budget.isUnknown(name)) return Lookup.NOT_FOUND;

        CompletableFuture<Lookup> mine = new CompletableFuture<>();
        CompletableFuture<Lookup> asking = askingByWord.putIfAbsent(name, mine);
        if (asking != null) return waitFor(asking);
        try {
            Lookup result = askDictionary(name);
            mine.complete(result);
            return result;
        } catch (Throwable e) {
            // 기다리던 요청도 같은 이유(사전 장애)를 받는다. 어떤 예외든 끝내 줘야 기다리던 요청이 멈추지 않는다
            mine.completeExceptionally(e);
            throw e;
        } finally {
            askingByWord.remove(name, mine);
        }
    }

    private Lookup askDictionary(String name) {
        // 위에서 확인한 뒤 줄에 서기 전에, 앞서 묻던 조회가 끝나 결과를 남겼을 수 있다
        if (budget.isUnknown(name)) return Lookup.NOT_FOUND;
        Word saved = withDb(() -> wordService.findSaved(name).orElse(null));
        if (saved != null) return new Lookup(saved, false);

        // 자리는 서버 전체가 함께 쓴다. 사전이 느릴 때 한 게임의 새 단어가 다른 게임을 오래 붙잡지 않게 기다리는 시간을 정한다
        if (!acquireDictionary()) throw new ServiceException("503-1", DICTIONARY_BUSY);
        Word word;
        try {
            // 자리를 얻은 뒤에 센다. 기다리다 실패한 요청이 하루 한도를 쓰지 않게 한다
            if (!budget.tryCall()) return Lookup.OVER_DAILY_LIMIT;
            word = wordService.findNoun(name).orElse(null);
        } finally {
            dictionary.release();
        }
        // 조회를 나눠 받는 줄에서 빠지기 전에 기억해야, 그 뒤에 온 요청이 사전을 다시 부르지 않는다
        if (word == null) budget.rememberUnknown(name);
        return new Lookup(word, false);
    }

    private boolean acquireDictionary() {
        try {
            return dictionary.tryAcquire(dictionaryWaitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 다른 요청이 하고 있는 조회를 기다린다. 그 조회가 던진 예외는 그대로 던진다 */
    private static Lookup waitFor(CompletableFuture<Lookup> asking) {
        try {
            return asking.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw e;
        }
    }

    /** @param word 사전에 있으면 그 단어, 없으면 null */
    private record Lookup(Word word, boolean overDailyLimit) {
        static final Lookup NOT_FOUND = new Lookup(null, false);
        static final Lookup OVER_DAILY_LIMIT = new Lookup(null, true);
    }

    /**
     * korean.isNoun 결과.
     *
     * @param noun  사전에 있는 명사면 true
     * @param error 확인하지 못했으면 그 이유(한도 초과, 사전 장애). 확인했으면 null
     */
    public record NounCheck(boolean noun, String error) {
        static NounCheck of(boolean noun) {
            return new NounCheck(noun, null);
        }

        static NounCheck failed(String error) {
            return new NounCheck(false, error);
        }
    }

    /**
     * korean.randomNoun 결과.
     *
     * @param word  고른 단어. 조건에 맞는 단어가 없으면 null
     * @param error 고르지 못했으면 그 이유(한도 초과, 사전 장애). 골랐거나 단어가 없으면 null
     */
    public record RandomNoun(String word, String error) {
        static RandomNoun of(String word) {
            return new RandomNoun(word, null);
        }

        static RandomNoun failed(String error) {
            return new RandomNoun(null, error);
        }
    }

    private <T> T withDb(Supplier<T> work) {
        db.acquireUninterruptibly();
        try {
            return work.get();
        } finally {
            db.release();
        }
    }

    @PreDestroy
    void shutdown() {
        shutdown(SHUTDOWN_WAIT);
    }

    /** 이미 받은 저장은 wait까지만 기다리고, 남은 것은 실패로 알린다. */
    void shutdown(Duration wait) {
        closing = true;
        try {
            CompletableFuture.allOf(lastByGame.values().toArray(CompletableFuture[]::new))
                    .get(wait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("서버를 내리면서 끝나지 않은 단어장 저장을 멈춥니다 (게임 {}개)", lastByGame.size());
        }
        executor.shutdownNow();
    }
}
