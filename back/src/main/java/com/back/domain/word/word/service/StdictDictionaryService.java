package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 표준국어대사전 Open API로 단어를 찾는 실제 사전.
 * 찾은 명사는 Word 테이블에 저장해 두고, 다음부터는 DB에서 먼저 찾는다. (하루 호출 한도를 아끼고 응답도 빨라진다)
 * <p>
 * 스프링 빈 애너테이션(@Service)을 붙이지 않는다. 어떤 구현을 쓸지는 DictionaryConfig가 고른다.
 * <p>
 * API 명세: https://kdict.korean.go.kr/standard/openapi/openApiInfo.do
 */
@Slf4j // log 필드를 만들어 준다
public class StdictDictionaryService implements DictionaryService, AutoCloseable {
    // 사전 API가 품사 이름으로 돌려주는 값. 끝말잇기는 명사만 쓴다.
    private static final String NOUN = "명사";
    // 검색 API의 pos 값 중 명사
    private static final int POS_NOUN = 1;
    // 한 번에 받을 수 있는 최대 개수 (API의 num 상한)
    private static final int MAX_PAGE_SIZE = 100;
    // 봇 후보를 받을 때의 한 쪽 크기 (API의 num 하한).
    // 시작 검색은 항목 하나에 약 0.1초가 걸린다(실제 서버에서 확인). 100개를 받으면 10초라서 가장 작게 받는다.
    private static final int BOT_PAGE_SIZE = 10;
    // 첫 쪽 말고 무작위로 더 받는 쪽 수. 늘리면 봇의 단어가 다양해지지만 새 글자마다 사전 호출도 그만큼 는다.
    // 첫 쪽까지 글자마다 최대 5번이라, 하루에 새 글자 2,000개를 받아도 10,000번으로 키의 하루 한도(50,000번) 안이다.
    private static final int RANDOM_PAGE_COUNT = 4;
    // DB에 그 글자로 시작하는 단어가 이만큼 있으면 사전 API를 부르지 않는다.
    // 다 받으면 50개쯤이지만 동음이의어 따위가 빠지므로 그보다 낮게 둔다. 너무 높으면 서버를 띄울 때마다 같은 글자를 다시 받는다.
    private static final int ENOUGH_CANDIDATES = 30;
    // 사전이 장애여도 DB에 이만큼 있으면 503-1 대신 DB 후보로 답한다.
    // 1개만 있어도 답하게 하지 않는 이유: 후보가 너무 적으면 봇이 낼 단어가 없어서, 사전 장애 때문에 봇이 진다.
    private static final int FALLBACK_CANDIDATES = 10;
    // API의 start(쪽 번호) 상한
    private static final int MAX_PAGE = 1000;
    // 봇이 낼 단어의 글자 수 범위. 아래는 끝말잇기 규칙(두 글자 이상)이고, 위는 지나치게 긴 표제어를 빼려는 것이다.
    private static final int BOT_MAX_LENGTH = 10;

    private final RestClient restClient;
    private final String apiKey;
    private final WordRepository wordRepository;
    private final ObjectMapper objectMapper;
    // 사전 호출을 다른 스레드에서 할 때 쓴다: 무작위 쪽을 응답과 상관없이 뒤에서 받을 때, 두음법칙 글자별 첫 쪽을 동시에 받을 때.
    // 운영은 가상 스레드, 테스트는 같은 스레드에서 바로 실행하는 것을 넣는다.
    private final Executor executor;

    // 이미 사전 API에서 후보를 받아 온 첫 글자. 같은 글자를 다시 물으면 API를 부르지 않고 DB에서만 찾는다.
    // 사전에 단어가 몇 개 없는 글자(DB에 쌓여도 ENOUGH_CANDIDATES에 못 미치는 글자)를 매번 다시 묻지 않으려는 것이다.
    // 서버를 다시 띄우면 비워진다. 여러 요청이 동시에 쓰므로 스레드에 안전한 Set을 쓴다.
    private final Set<Character> fetchedFirstChars = ConcurrentHashMap.newKeySet();

    /**
     * 모든 사전 호출을 같은 스레드에서 하는 사전을 만든다. 테스트에서 결과를 바로 확인하려고 둔다.
     * 운영은 DictionaryConfig가 아래 생성자로 뒤에서 도는 실행기를 넣는다.
     *
     * @param restClient     사전 검색 주소(search.do)를 기본 주소로 가진 HTTP 클라이언트
     * @param apiKey         사전 Open API 인증 키
     * @param wordRepository 찾은 단어를 저장하고 다시 찾는 데 쓴다
     * @param objectMapper   응답 JSON을 읽는 데 쓴다
     */
    public StdictDictionaryService(
            RestClient restClient,
            String apiKey,
            WordRepository wordRepository,
            ObjectMapper objectMapper
    ) {
        // Runnable::run은 넘겨받은 작업을 부른 스레드에서 바로 실행한다. (기다리지 않는 효과가 없다)
        this(restClient, apiKey, wordRepository, objectMapper, Runnable::run);
    }

    /**
     * @param restClient         사전 검색 주소(search.do)를 기본 주소로 가진 HTTP 클라이언트
     * @param apiKey             사전 Open API 인증 키
     * @param wordRepository     찾은 단어를 저장하고 다시 찾는 데 쓴다
     * @param objectMapper       응답 JSON을 읽는 데 쓴다
     * @param executor       사전 호출을 다른 스레드에서 할 때 쓴다. 무작위 쪽 받기와 두음법칙 글자별 동시 조회 (WORD-72).
     *                       ExecutorService면 이 사전이 닫을 때 함께 닫는다(close 참고).
     */
    public StdictDictionaryService(
            RestClient restClient,
            String apiKey,
            WordRepository wordRepository,
            ObjectMapper objectMapper,
            Executor executor
    ) {
        this.restClient = restClient;
        this.apiKey = apiKey;
        this.wordRepository = wordRepository;
        this.objectMapper = objectMapper;
        this.executor = executor;
    }

    /**
     * 서버가 내려갈 때 스프링이 부른다. (@Bean의 destroyMethod 기본값이 빈의 close 메서드를 찾아 부른다)
     * 실행기가 ExecutorService면 닫는다. close는 이미 시작한 받기가 끝날 때까지(무작위 쪽을 차례로 받는 중이면 남은 쪽까지) 기다린다.
     * <p>
     * 실행기를 설정 클래스가 아니라 여기서 닫는 이유: 이 빈은 WordRepository를 받아 만들어져서, 스프링은 JPA를 닫기 전에
     * 이 빈을 먼저 정리한다. 그래서 닫히기를 기다리는 동안 뒤에서 하는 저장이 닫힌 DB 연결 때문에 실패하지 않는다.
     */
    @Override
    public void close() {
        if (executor instanceof ExecutorService executorService) {
            log.info("사전 실행기를 닫습니다.");
            executorService.close();
        }
    }

    /**
     * DB에 저장된 단어면 그대로 돌려주고, 없을 때만 사전 API를 부른다.
     * API에서 명사를 찾으면 Word로 저장해서, 같은 단어를 다시 물을 때는 API를 부르지 않는다.
     * 사전에 없는 단어는 저장하지 않으므로, 없는 단어를 물을 때마다 API를 한 번 부른다.
     *
     * @throws ServiceException 사전 API에 연결할 수 없거나 응답을 읽을 수 없으면 503-1
     */
    @Override
    public Optional<DictionaryEntry> findNoun(String name) {
        if (name == null || name.isEmpty()) {
            return Optional.empty();
        }

        // 글자가 같은 단어(동음이의어)가 여러 건이면 먼저 저장된 것을 쓴다.
        Optional<Word> cached = wordRepository.findFirstByNameOrderByIdAsc(name);

        if (cached.isPresent()) {
            return cached.map(DictionaryEntry::from);
        }

        // 일치 검색. 품사 조건은 걸지 않고 받은 뒤에 거른다. (자세히 찾기 옵션 없이도 동작하는 가장 단순한 요청이다)
        // 기본은 10개만 준다. 동음이의어가 10개를 넘는 글자(예: "배")에서 명사가 뒤쪽에 있어도 놓치지 않게 최대로 받는다.
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("q", name);
        params.put("num", MAX_PAGE_SIZE);

        List<DictionaryEntry> found = search(params).entries().stream()
                .filter(entry -> entry.name().equals(name))
                .toList();

        if (found.isEmpty()) {
            return Optional.empty();
        }

        // 동음이의어가 여러 건이어도 첫 번째 한 건만 저장한다. 끝말잇기에는 글자만 같으면 충분하다.
        return Optional.of(DictionaryEntry.from(saveIfAbsent(List.of(found.get(0))).get(0)));
    }

    /**
     * 그 글자로 시작하는 명사를 돌려준다.
     * DB에 그 글자로 시작하는 단어가 충분히 있으면 DB에서만 찾는다.
     * 모자라면 사전 API에서 첫 쪽 10개를 받아 저장한 뒤 DB에서 찾는다.
     * DB에는 사용자가 낸 단어도 쌓이므로 후보는 시간이 지날수록 늘어난다.
     * <p>
     * 사전의 모든 단어를 돌려주지는 못한다. 시작 검색이 느려서(10개에 약 1초) 조금씩만 받는다.
     * 첫 쪽만 받으면 가나다순으로 앞쪽 단어만 모여서(예: "무"는 "무가", "무가내"…) 봇이 늘 비슷한 단어를 낸다.
     * 그래서 서로 다른 쪽을 무작위로 몇 개(RANDOM_PAGE_COUNT) 더 받아 후보를 섞는다.
     * 이 무작위 쪽은 응답을 기다리지 않고 뒤에서 받는다(WORD-72). 그래서 그 글자로 처음 이을 때는 첫 쪽 단어만 후보이고,
     * 무작위 쪽 단어는 저장된 뒤의 요청부터 섞인다. 응답 시간에서 시작 검색 한 번(약 1초)을 빼려고 이 차이를 받아들인다.
     *
     * @throws ServiceException 사전 API에 연결할 수 없거나 응답을 읽을 수 없고,
     *                          DB에 있는 후보도 FALLBACK_CANDIDATES개보다 적으면 503-1
     */
    @Override
    public List<DictionaryEntry> findNounsStartingWith(char firstChar) {
        String firstCharText = String.valueOf(firstChar);

        // 실패하면 Set에 넣지 않으므로, 다음 요청에서 다시 시도한다.
        if (!fetchedFirstChars.contains(firstChar)
                // 범주를 아는 단어만 센다. 범주를 저장하기 전에 쌓인 단어뿐인 글자는 한 번 더 받아서 범주를 채운다.
                // (범주를 모르면 쉬움 난이도의 봇이 쉬운 단어를 가려낼 수 없다)
                // 채워지는 것은 이번에 받은 쪽에 든 단어뿐이다. 예전에 다른 쪽에서 받은 단어와 사용자가 낸 단어는
                // 범주가 빈 채로 남고, 한 번 받은 글자는 서버를 다시 띄울 때까지 다시 받지 않는다.
                // 그래서 쉬움 후보가 DB에 쌓인 단어보다 적을 수 있다. (쉬운 후보가 없으면 쉬움 봇이 진다)
                && wordRepository.countByFirstCharAndCategoryIsNotNull(firstCharText) < ENOUGH_CANDIDATES) {
            // LinkedHashMap은 넣은 순서를 지킨다. 요청 주소의 파라미터 순서가 매번 같아야 로그와 테스트에서 알아보기 쉽다.
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("q", firstCharText);
            // 아래 조건들은 자세히 찾기(advanced=y)일 때만 적용된다.
            params.put("advanced", "y");
            params.put("method", "start");
            params.put("type1", "word"); // 구, 관용구, 속담을 뺀다
            params.put("pos", POS_NOUN);
            params.put("letter_s", WordRuleValidator.MIN_LENGTH);
            params.put("letter_e", BOT_MAX_LENGTH);
            params.put("num", BOT_PAGE_SIZE);

            SearchResult firstPage;
            try {
                firstPage = search(params);
            } catch (ServiceException e) {
                // 받은 글자로 표시하지 않으므로 다음 요청에서 다시 시도한다.
                if (wordRepository.countByFirstCharAndCategoryIsNotNull(firstCharText) < FALLBACK_CANDIDATES) throw e;

                log.warn("사전에서 봇 후보를 받지 못해 DB에 있는 단어로 답합니다. (q={})", firstCharText, e);
                return findSavedNouns(firstCharText);
            }
            saveIfAbsent(distinctByName(firstPage.entries()));
            // 첫 쪽을 저장한 지금 표시한다. 무작위 쪽을 받는 동안 같은 글자 요청이 와도 사전을 다시 부르지 않게 하려는 것이다.
            // 무작위 쪽이 실패해도 다시 받지 않는다. 첫 쪽으로 후보는 이미 있고, 서버를 다시 띄우면 다시 받는다.
            fetchedFirstChars.add(firstChar);

            // 전체 쪽 수. 나머지가 있으면 한 쪽이 더 있으므로 올림한다.
            int pageCount = Math.min(MAX_PAGE, (firstPage.total() + BOT_PAGE_SIZE - 1) / BOT_PAGE_SIZE);

            if (pageCount > 1) {
                // start는 "몇 번째 단어부터"가 아니라 "몇 번째 쪽"이다. 첫 쪽은 이미 받았으므로 2쪽부터 고른다.
                // 첫 쪽을 뺀 쪽 수(pageCount - 1)보다 많이 뽑으려 하면, distinct가 새 쪽을 찾지 못해 영원히 끝나지 않는다.
                List<Integer> randomPages = ThreadLocalRandom.current()
                        .ints(2, pageCount + 1)
                        .distinct()
                        .limit(Math.min(RANDOM_PAGE_COUNT, pageCount - 1))
                        .boxed()
                        .toList();

                try {
                    // 쪽마다 작업을 나누지 않고 한 작업에서 차례로 받는다. 사전 서버에 요청이 한꺼번에 몰리지 않는다.
                    // 한 쪽을 받지 못해도 fetchRandomPage가 로그만 남기므로 다음 쪽을 이어서 받는다.
                    executor.execute(() -> randomPages.forEach(page -> {
                        Map<String, Object> randomPageParams = new LinkedHashMap<>(params);
                        randomPageParams.put("start", page);
                        fetchRandomPage(firstCharText, randomPageParams);
                    }));
                } catch (RejectedExecutionException e) {
                    // 서버가 내려가는 중이라 실행기가 닫혔다. 무작위 쪽은 없어도 되는 작업이라 요청을 실패시키지 않고 넘어간다.
                    // (실제로는 톰캣이 처리 중인 요청을 끝낸 뒤에 실행기를 닫아서 드물다. PR #84 리뷰)
                    log.warn("실행기가 닫혀 봇 후보의 무작위 쪽을 받지 않습니다. (q={}, start={})", firstCharText, randomPages);
                }
            }
        }

        return findSavedNouns(firstCharText);
    }

    /** DB에 저장된, 그 글자로 시작하는 명사를 돌려준다. 사전 API는 부르지 않는다. */
    private List<DictionaryEntry> findSavedNouns(String firstCharText) {
        return wordRepository.findByFirstChar(firstCharText).stream()
                .map(DictionaryEntry::from)
                .toList();
    }

    /**
     * 여러 글자로 시작하는 명사를 한꺼번에 찾는다. 글자가 둘 이상이면 글자마다 다른 스레드에서 동시에 찾는다.
     * 두음법칙으로 시작 글자가 둘이 되는 경우(예: "력"·"역") 첫 쪽 검색 두 번(각 약 1초)을 차례로 기다리지 않으려는 것이다. (WORD-72)
     * <p>
     * 트랜잭션 안에서 불리면 동시에 하지 않고 차례로 찾는다. 다른 스레드는 부른 쪽의 트랜잭션에 참여하지 않아,
     * 아직 커밋하지 않은 데이터를 보지 못하고 부른 쪽이 롤백돼도 다른 스레드가 저장한 단어는 남기 때문이다.
     * (단어 제출은 사전 조회를 트랜잭션 밖에서 하므로 동시에 찾는다. WORD-59)
     *
     * @throws ServiceException 어느 한 글자라도 findNounsStartingWith가 실패하면 503-1
     */
    @Override
    public List<DictionaryEntry> findNounsStartingWithAny(List<Character> firstChars) {
        // 한 글자면 스레드를 옮길 이유가 없다. 대부분의 글자가 여기에 해당한다.
        // 트랜잭션 안이면 차례로 찾는다. "트랜잭션 밖에서 불러야 한다"를 주석이 아니라 코드로 지키려는 것이다. (PR #90 리뷰)
        if (firstChars.size() <= 1 || TransactionSynchronizationManager.isActualTransactionActive()) {
            return DictionaryService.super.findNounsStartingWithAny(firstChars);
        }

        // 모두 먼저 출발시킨 뒤에 기다린다. 출발과 기다림을 한 스트림에서 섞으면 하나씩 차례로 기다리게 된다.
        List<CompletableFuture<List<DictionaryEntry>>> futures = firstChars.stream()
                .map(firstChar -> supplyInBackground(firstChar))
                .toList();

        // 한 글자가 실패해도 다른 글자의 작업은 멈추지 않고 끝까지 돌아 저장까지 한다. 일부러 그대로 둔다.
        // 사전 장애 때 하루 한도를 한 번 더 쓸 수 있지만(차례로 부를 때는 앞 글자가 실패하면 뒤 글자를 부르지 않았다),
        // 이미 출발한 HTTP 요청은 취소해도 멈추지 않고, 성공한 글자의 단어는 다음 요청의 후보로 쓰인다.
        try {
            // join은 그 글자의 결과가 올 때까지 기다린다. 둘 다 이미 달리고 있어서 걸리는 시간은 더 느린 하나만큼이다.
            return futures.stream()
                    .flatMap(future -> future.join().stream())
                    .toList();
        } catch (CompletionException e) {
            // join은 작업에서 난 예외를 CompletionException으로 감싸서 던진다.
            // 그대로 두면 503-1(사전 장애)이 아니라 500으로 나가므로, 원래 예외(ServiceException)를 꺼내 다시 던진다.
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw e;
        }
    }

    /**
     * 한 글자의 명사 찾기를 실행기에서 시작한다.
     * 실행기가 닫혀 있으면(서버가 내려가는 중) 부른 스레드에서 바로 찾는다. 결과가 꼭 필요한 작업이라 건너뛸 수 없다.
     */
    private CompletableFuture<List<DictionaryEntry>> supplyInBackground(char firstChar) {
        try {
            return CompletableFuture.supplyAsync(() -> findNounsStartingWith(firstChar), executor);
        } catch (RejectedExecutionException e) {
            return CompletableFuture.completedFuture(findNounsStartingWith(firstChar));
        }
    }

    /**
     * 봇 후보의 무작위 쪽을 받아 저장한다. 응답과 상관없이 뒤에서 실행된다.
     * <p>
     * 예외를 밖으로 던지지 않는다. 이 작업의 결과를 기다리는 쪽이 없어서, 던지면 아무도 받지 못하고 사라진다.
     * 실패해도 사용자 응답은 이미 나갔고 첫 쪽 후보가 있으므로 로그만 남긴다.
     *
     * @param firstCharText 후보의 첫 글자
     * @param params        무작위 쪽 번호(start)까지 넣은 검색 조건
     */
    private void fetchRandomPage(String firstCharText, Map<String, Object> params) {
        try {
            // 사전을 먼저 부른다. 실패하거나 결과가 없으면 DB를 조회할 필요가 없고(운영 DB 연결은 5개뿐),
            // 아래 동음이의어 비교도 사전 응답을 기다린 뒤의 DB 상태로 해야 그사이 저장된 단어까지 본다. (PR #84 리뷰)
            List<DictionaryEntry> entries = distinctByName(search(params).entries());

            if (entries.isEmpty()) {
                return;
            }

            // 첫 쪽과 따로 저장하므로, 이미 DB에 있는 단어와 글자는 같고 번호가 다른 항목(동음이의어)은 뺀다.
            // 모두 저장하면 봇이 무작위로 고를 때 그 단어가 더 자주 뽑힌다.
            // 번호까지 같은 항목은 같은 단어라 남긴다. saveIfAbsent가 범주 없이 저장돼 있던 단어의 범주를 채운다.
            List<Word> saved = wordRepository.findByFirstChar(firstCharText);
            Set<String> savedNames = saved.stream().map(Word::getName).collect(Collectors.toSet());
            Set<String> savedCodes = saved.stream().map(Word::getDictionaryCode).collect(Collectors.toSet());

            saveIfAbsent(entries.stream()
                    .filter(entry -> savedCodes.contains(entry.dictionaryCode()) || !savedNames.contains(entry.name()))
                    .toList());
        } catch (RuntimeException e) {
            // 사전 호출 실패(503-1)는 search가 원인을 이미 남겼다. 여기서는 무작위 쪽을 못 받았다는 것만 남긴다.
            log.warn("봇 후보의 무작위 쪽을 받지 못했습니다: {} ({})", e.getClass().getSimpleName(), describe(params));
        }
    }

    /**
     * 로그에 남길 검색 조건 요약. 어떤 종류의 호출이 느린지 구분할 만큼만 남긴다.
     * 인증 키는 params에 없고 요청 주소를 만들 때만 붙으므로, 여기서 키가 새어 나갈 일은 없다.
     *
     * @param params 검색 조건
     * @return 예: "method=start, q=력, start=37". 일치 검색은 method가 없어 exact로, 첫 쪽은 start가 없어 1로 적는다.
     */
    private static String describe(Map<String, Object> params) {
        return "method=%s, q=%s, start=%s".formatted(
                params.getOrDefault("method", "exact"), params.get("q"), params.getOrDefault("start", 1));
    }

    /**
     * System.nanoTime()으로 잰 시작 시점부터 지금까지 걸린 시간.
     *
     * @param startedAt 시작할 때의 System.nanoTime() 값
     * @return 걸린 시간 (밀리초)
     */
    private static long elapsedMillis(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    /**
     * 사전 검색 API를 부르고, 응답에서 쓸 수 있는 명사만 골라 돌려준다.
     *
     * @param params 검색 조건. 인증 키와 응답 형식은 여기서 붙인다.
     */
    private SearchResult search(Map<String, Object> params) {
        String body;
        // 호출 하나가 얼마나 걸리는지 로그로 남긴다. 느린 제출이 어느 호출 때문인지 운영 로그로 구분하려고 (WORD-72)
        // nanoTime은 경과 시간 전용이다. 벽시계(currentTimeMillis)는 서버 시간이 맞춰질 때 바뀌어 값이 튈 수 있다.
        long startedAt = System.nanoTime();

        try {
            // 응답을 String이 아니라 byte[]로 받는다. 응답 헤더에 문자 인코딩이 없으면 String 변환이 한글을 깨뜨릴 수 있어서,
            // 명세에 적힌 UTF-8로 직접 읽는다.
            byte[] bytes = restClient.get()
                    .uri(uriBuilder -> {
                        uriBuilder.queryParam("key", apiKey).queryParam("req_type", "json");
                        params.forEach(uriBuilder::queryParam);
                        return uriBuilder.build();
                    })
                    .retrieve()
                    .body(byte[].class);

            body = bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            // 연결 실패, 시간 초과, 4xx·5xx 응답이 모두 여기로 온다.
            // 예외 메시지에는 인증 키가 든 요청 주소가 담길 수 있어서, 예외 종류만 로그에 남긴다.
            log.error("사전 API 호출에 실패했습니다: {} ({}ms, {})",
                    e.getClass().getSimpleName(), elapsedMillis(startedAt), describe(params));
            throw unavailable();
        }

        // HTTP 응답을 받은 시점까지만 잰다. JSON 읽기는 수 ms라 사전 서버의 응답 시간을 보려는 목적에서 뺀다.
        log.info("사전 API 호출: {}ms, {}", elapsedMillis(startedAt), describe(params));

        // 검색 결과가 없으면 본문이 비어서 온다. (실제 서버에서 확인)
        // 주의: 인증 키가 틀렸을 때도 오류 본문이 아니라 빈 본문이 와서, 결과 없음과 구분할 수 없다.
        if (body.isBlank()) {
            return SearchResult.EMPTY;
        }

        JsonNode root;

        try {
            root = objectMapper.readTree(body);
        } catch (RuntimeException e) {
            log.error("사전 API 응답을 JSON으로 읽을 수 없습니다: {}", e.getClass().getSimpleName());
            throw unavailable();
        }

        // 키가 틀렸거나 요청 값이 잘못되면 HTTP 상태와 상관없이 본문에 error가 온다.
        JsonNode error = root.path("error");

        if (!error.isMissingNode()) {
            log.error("사전 API가 오류를 돌려주었습니다: code={}, message={}",
                    error.path("error_code").asString(""), error.path("message").asString(""));
            throw unavailable();
        }

        // 마지막 쪽을 넘겨 요청하면 channel이 없는 JSON이 온다. 그때는 항목이 없는 것으로 읽힌다.
        JsonNode channel = root.path("channel");
        List<DictionaryEntry> entries = new ArrayList<>();

        for (JsonNode item : asList(channel.path("item"))) {
            toEntry(item).ifPresent(entries::add);
        }

        return new SearchResult(channel.path("total").asInt(0), entries);
    }

    /**
     * 검색 한 번의 결과.
     *
     * @param total   조건에 맞는 전체 항목 수 (이번에 받은 수가 아니다). 쪽 수를 계산하는 데 쓴다.
     * @param entries 이번에 받은 항목 중 끝말잇기에 쓸 수 있는 명사
     */
    private record SearchResult(int total, List<DictionaryEntry> entries) {
        static final SearchResult EMPTY = new SearchResult(0, List.of());
    }

    /**
     * 글자가 같은 항목은 첫 번째만 남긴다.
     * 사전은 동음이의어를 따로따로 주는데(예: "무가" 5건), 그대로 저장하면 봇이 무작위로 고를 때 그 글자가 더 자주 뽑힌다.
     */
    private static List<DictionaryEntry> distinctByName(List<DictionaryEntry> entries) {
        Map<String, DictionaryEntry> entryByName = new LinkedHashMap<>();
        entries.forEach(entry -> entryByName.putIfAbsent(entry.name(), entry));

        return List.copyOf(entryByName.values());
    }

    /**
     * 응답의 항목 하나를 사전 항목으로 바꾼다. 끝말잇기에 쓸 수 없는 항목이면 빈 Optional.
     */
    private Optional<DictionaryEntry> toEntry(JsonNode item) {
        // 뜻풀이는 sense 안에 있다. 항목 하나에 뜻이 여러 개면 첫 번째를 쓴다.
        List<JsonNode> senses = asList(item.path("sense"));
        JsonNode sense = senses.isEmpty() ? objectMapper.missingNode() : senses.get(0);

        String code = item.path("target_code").asString("");
        String name = normalize(item.path("word").asString(""));
        String pos = item.path("pos").asString("");
        String definition = sense.path("definition").asString("").strip();

        if (code.isEmpty() || definition.isEmpty() || !NOUN.equals(pos)) {
            return Optional.empty();
        }

        // 사용자에게 적용하는 규칙(두 글자 이상, 한글 음절만)에 맞지 않는 표제어는 받지 않는다.
        if (name.length() < WordRuleValidator.MIN_LENGTH || !WordRuleValidator.isHangulSyllables(name)) {
            return Optional.empty();
        }

        // 범주(type)와 전문 분야(cat)는 쉬움 난이도의 봇이 쉬운 단어를 가려내는 데 쓴다.
        // 주의: cat은 API 명세의 응답 필드 표에는 있지만 검색 응답에는 오지 않는다. (실제 서버에서 확인, WORD-73)
        // sense에는 definition, link, type만 오고, 전문어("심근경색")와 인명도 type이 "일반어"다.
        // 그래서 전문 분야는 늘 빈 문자열로 저장되고, 인명 따위는 뜻풀이로 가려낸다. (DictionaryEntry.isObscure)
        String category = sense.path("type").asString("");
        String specialty = sense.path("cat").asString("");

        return Optional.of(new DictionaryEntry(code, name, definition, NOUN, category.isEmpty() ? null : category, specialty));
    }

    /**
     * 표제어에서 구분 기호와 공백을 지운다.
     * 사전은 표제어에 형태소 경계(-)와 띄어 쓸 수 있는 자리(^)를 표시하는데, 단어 자체의 글자는 아니다. (예: "사과-나무" → "사과나무")
     */
    static String normalize(String word) {
        return word.replace("-", "").replace("^", "").replaceAll("\\s", "");
    }

    /**
     * 아직 DB에 없는 항목만 Word로 저장하고, 항목과 같은 순서로 Word를 돌려준다.
     * 다른 요청이 같은 단어를 먼저 저장해 유니크 제약(dictionaryCode)에 걸리면, 다시 조회해서 한 번 더 저장한다.
     */
    private List<Word> saveIfAbsent(List<DictionaryEntry> entries) {
        try {
            return trySaveIfAbsent(entries);
        } catch (DataIntegrityViolationException e) {
            // 바깥 트랜잭션 안이면 다시 시도해도 소용없다. 그 트랜잭션은 이미 롤백 전용이라, 여기서 예외를 삼키면
            // 나중에 커밋할 때 원인을 알 수 없는 UnexpectedRollbackException으로 바뀐다. 원래 예외를 그대로 올린다.
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                throw e;
            }

            // "조회했을 때는 없었는데 저장할 때는 있는" 경우다. 사전 조회를 트랜잭션 밖으로 뺀 뒤로(WORD-59),
            // 같은 글자로 동시에 들어온 요청 둘이 각자 사전을 부르고 같은 단어를 저장하려 할 수 있다.
            // saveAll은 자기 트랜잭션에서 돌아 통째로 롤백되었으므로, 다시 조회하면 상대가 저장한 단어가 보인다.
            //
            // 한 번만 다시 시도한다. 또 실패하면 경쟁이 아니라 다른 문제이므로 그대로 올린다.
            log.info("다른 요청이 같은 단어를 먼저 저장해서 다시 조회합니다.");
            return trySaveIfAbsent(entries);
        }
    }

    /**
     * saveIfAbsent의 한 번 시도. 이미 있는 단어는 조회하고, 없는 단어만 저장한다.
     */
    private List<Word> trySaveIfAbsent(List<DictionaryEntry> entries) {
        if (entries.isEmpty()) {
            return List.of();
        }

        // 응답 안에 같은 번호가 두 번 오더라도 한 번만 저장하도록 번호로 묶는다.
        Map<String, DictionaryEntry> entryByCode = new LinkedHashMap<>();
        entries.forEach(entry -> entryByCode.putIfAbsent(entry.dictionaryCode(), entry));

        // 항목마다 따로 조회하지 않고, 이미 있는 것을 한 번에 가져온다.
        Map<String, Word> wordByCode = wordRepository.findByDictionaryCodeIn(entryByCode.keySet()).stream()
                .collect(Collectors.toMap(Word::getDictionaryCode, Function.identity()));

        // 이미 있는 단어는 그대로 두되, 범주가 비어 있으면 채운다.
        // 트랜잭션 밖에서 불려도 저장되도록 변경 감지에 기대지 않고 직접 저장한다.
        // 응답에도 범주가 없는 항목은 채울 것이 없으므로 저장하지 않는다.
        List<Word> wordsToFill = wordByCode.values().stream()
                .filter(word -> word.getCategory() == null)
                .filter(word -> entryByCode.get(word.getDictionaryCode()).category() != null)
                .toList();
        wordsToFill.forEach(word -> {
            DictionaryEntry entry = entryByCode.get(word.getDictionaryCode());
            word.fillCategoryIfAbsent(entry.category(), entry.specialty());
        });
        wordRepository.saveAll(wordsToFill);

        List<Word> newWords = entryByCode.values().stream()
                .filter(entry -> !wordByCode.containsKey(entry.dictionaryCode()))
                                .map(DictionaryEntry::toWord)
                .toList();

        wordRepository.saveAll(newWords).forEach(word -> wordByCode.put(word.getDictionaryCode(), word));

        return entries.stream()
                .map(entry -> wordByCode.get(entry.dictionaryCode()))
                .toList();
    }

    /**
     * JSON 노드를 목록으로 다룬다. 항목이 하나일 때 배열이 아니라 객체로 오는 응답도 같은 코드로 읽으려는 것이다.
     */
    private static List<JsonNode> asList(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) {
            return List.of();
        }

        if (node.isArray()) {
            List<JsonNode> nodes = new ArrayList<>();
            node.forEach(nodes::add);
            return nodes;
        }

        return List.of(node);
    }

    /**
     * 사전을 쓸 수 없을 때의 응답. 사용자의 단어가 틀린 것이 아니므로 400이 아니라 503으로 알린다.
     */
    private static ServiceException unavailable() {
        return new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
