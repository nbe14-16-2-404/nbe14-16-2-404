package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.RequestMatcher;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 실제 사전 구현(StdictDictionaryService)을 확인한다.
 * 진짜 사전 서버를 부르지 않는다. MockRestServiceServer가 요청을 가로채서, 정해 둔 응답을 대신 돌려준다.
 * 그래서 인증 키 없이, 하루 호출 한도를 쓰지 않고, 장애 상황까지 테스트할 수 있다.
 * <p>
 * 응답 JSON은 실제 서버 응답(2026-12-21 확인)과 같은 모양으로 만들었다. 서버 응답이 바뀌면 여기 예시부터 고친다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional // 테스트가 끝나면 롤백해서 저장한 단어가 다른 테스트에 남지 않게 한다
// 스프링이 만드는 사전 빈은 가짜 사전으로 둔다. 실제 사전은 아래에서 직접 만들어 테스트한다.
@TestPropertySource(properties = "custom.dictionary.apiKey=")
public class StdictDictionaryServiceTest {
    private static final String SEARCH_URL = "https://dictionary.test/api/search.do";
    private static final String API_KEY = "test-key";

    @Autowired
    private WordRepository wordRepository;
    @Autowired
    private ObjectMapper objectMapper;

    private MockRestServiceServer server;
    // server에 묶인 클라이언트. 실행기만 다른 사전을 따로 만들 때 쓴다.
    private RestClient restClient;
    private StdictDictionaryService dictionaryService;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(SEARCH_URL);
        // 이 builder로 만든 RestClient의 요청은 네트워크로 나가지 않고 server가 받는다.
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        dictionaryService = new StdictDictionaryService(restClient, API_KEY, wordRepository, objectMapper);
    }

    /**
     * 트랜잭션 없이 도는 테스트(병렬 조회)가 저장한 단어를 지운다.
     * 그 테스트들은 롤백되지 않아서, 지우지 않으면 다른 테스트에 단어가 남는다.
     * 트랜잭션 안에서 도는 테스트에서는 이 삭제도 함께 롤백되므로 영향이 없다.
     */
    @AfterEach
    void deleteWordsSavedWithoutTransaction() {
        wordRepository.deleteAll(wordRepository.findByDictionaryCodeIn(List.of("990001", "990002", "990003", "990004")));
    }

    /**
     * 뒤에서 실행할 작업을 바로 실행하지 않고 모아 두는 사전을 만든다.
     * 테스트가 원하는 때에 작업을 실행해서, "응답 시점"과 "뒤에서 받은 뒤"를 나눠 확인하려는 것이다.
     *
     * @param queued 뒤로 미룬 작업이 쌓이는 목록
     */
    private StdictDictionaryService dictionaryDeferringTo(List<Runnable> queued) {
        return new StdictDictionaryService(restClient, API_KEY, wordRepository, objectMapper, queued::add);
    }

    /**
     * 응답 항목 하나의 JSON. 명세 예시와 같은 모양이다.
     */
    private static String item(String targetCode, String word, String pos, String definition) {
        return """
                {
                  "target_code": "%s",
                  "word": "%s",
                  "sup_no": "1",
                  "pos": "%s",
                  "sense": {
                    "definition": "%s",
                    "link": "https://kdict.korean.go.kr/standard/view.do?word_no=%s",
                    "type": "일반어"
                  }
                }
                """.formatted(targetCode, word, pos, definition, targetCode);
    }

    /**
     * 검색 결과 응답 전체의 JSON.
     */
    private static String searchResult(String... items) {
        return searchResult(items.length, items);
    }

    /**
     * 검색 결과 응답 전체의 JSON. total은 이번에 받은 수가 아니라 조건에 맞는 전체 수다.
     */
    private static String searchResult(int total, String... items) {
        return """
                {
                  "channel": {
                    "title": "표준국어대사전 오픈 API - 사전 검색",
                    "total": %d,
                    "start": 1,
                    "num": 10,
                    "item": [%s]
                  }
                }
                """.formatted(total, String.join(",", items));
    }

    /**
     * 요청 주소의 쿼리 문자열(한글은 풀어서)에 주어진 글자가 모두 들어 있는지 확인한다.
     */
    private static RequestMatcher queryContains(String... parts) {
        return request -> assertThat(request.getURI().getQuery()).contains(parts);
    }

    @Test
    @DisplayName("findNoun - 사전 API에서 명사를 찾으면 돌려주고 Word로 저장한다")
    void t1() {
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(queryContains("key=test-key", "req_type=json", "q=나무"))
                // 한글 검색어는 UTF-8로 인코딩해서 보낸다.
                .andExpect(request -> assertThat(request.getURI().getRawQuery()).contains("q=%EB%82%98%EB%AC%B4"))
                .andRespond(withSuccess(
                        searchResult(item("404765", "나무", "명사", "줄기나 가지가 목질로 된 여러해살이 식물.")),
                        MediaType.APPLICATION_JSON
                ));

        Optional<DictionaryEntry> found = dictionaryService.findNoun("나무");

        assertThat(found).contains(
                // 응답의 범주(type)는 담고, 전문 분야(cat)는 응답에 없으므로 빈 문자열이다.
                new DictionaryEntry("404765", "나무", "줄기나 가지가 목질로 된 여러해살이 식물.", "명사", "일반어", "")
        );
        assertThat(wordRepository.findByDictionaryCode("404765")).isPresent();
        server.verify();
    }

    @Test
    @DisplayName("findNoun - 한 번 찾은 단어는 DB에서 찾고 사전 API를 다시 부르지 않는다")
    void t2() {
        // 요청이 한 번만 와야 한다. 두 번 오면 MockRestServiceServer가 테스트를 실패시킨다.
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(item("404765", "나무", "명사", "줄기나 가지가 목질로 된 여러해살이 식물.")),
                        MediaType.APPLICATION_JSON
                ));

        Optional<DictionaryEntry> first = dictionaryService.findNoun("나무");
        Optional<DictionaryEntry> second = dictionaryService.findNoun("나무");

        assertThat(second).isEqualTo(first);
        server.verify();
    }

    @Test
    @DisplayName("findNoun - 이미 DB에 있는 단어는 사전 API를 한 번도 부르지 않는다")
    void t3() {
        wordRepository.save(new Word("700001", "하늘", "지평선이나 수평선 위로 보이는 무한대의 넓은 공간.", "명사"));

        // 기대한 요청이 없으므로, 요청이 하나라도 나가면 테스트가 실패한다.
        Optional<DictionaryEntry> found = dictionaryService.findNoun("하늘");

        assertThat(found).map(DictionaryEntry::dictionaryCode).contains("700001");
        server.verify();
    }

    @Test
    @DisplayName("findNoun - 사전에 없는 단어는 빈 Optional이고 저장하지 않는다")
    void t4() {
        long countBefore = wordRepository.count();

        // 실제 서버는 결과가 없으면 빈 본문을 준다.
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        assertThat(dictionaryService.findNoun("없는단어")).isEmpty();
        assertThat(wordRepository.count()).isEqualTo(countBefore);
    }

    @Test
    @DisplayName("findNoun - 명사가 아닌 단어는 빈 Optional이다")
    void t5() {
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(item("500001", "먹다", "동사", "음식 따위를 입을 통하여 배 속에 들여보내다.")),
                        MediaType.APPLICATION_JSON
                ));

        assertThat(dictionaryService.findNoun("먹다")).isEmpty();
    }

    @Test
    @DisplayName("findNoun - 표제어의 구분 기호(-, ^)와 공백을 지운 글자로 비교하고 저장한다")
    void t6() {
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(item("600001", " 사과-나무 ", "명사", "사과가 열리는 나무.")),
                        MediaType.APPLICATION_JSON
                ));

        Optional<DictionaryEntry> found = dictionaryService.findNoun("사과나무");

        assertThat(found).map(DictionaryEntry::name).contains("사과나무");
        assertThat(wordRepository.findByDictionaryCode("600001")).map(Word::getName).contains("사과나무");
        assertThat(StdictDictionaryService.normalize("사과^나무")).isEqualTo("사과나무");
    }

    @Test
    @DisplayName("findNoun - 동음이의어가 여러 건이면 첫 번째 명사 한 건만 저장한다")
    void t7() {
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(
                                item("800001", "배", "명사", "한 글자라서 받지 않는 항목."),
                                item("800002", "사과", "동사", "명사가 아니라서 받지 않는 항목."),
                                item("800003", "사과", "명사", "사과나무의 열매."),
                                item("800004", "사과", "명사", "자기의 잘못을 인정하고 용서를 빎.")
                        ),
                        MediaType.APPLICATION_JSON
                ));

        assertThat(dictionaryService.findNoun("사과")).map(DictionaryEntry::dictionaryCode).contains("800003");
        assertThat(wordRepository.findByDictionaryCode("800003")).isPresent();
        assertThat(wordRepository.findByDictionaryCode("800004")).isEmpty();
    }

    @Test
    @DisplayName("findNoun - 항목이 하나일 때 배열이 아닌 객체로 오고 번호가 숫자로 와도 읽는다")
    void t8() {
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "channel": {
                            "total": 1,
                            "item": {
                              "target_code": 404765,
                              "word": "나무",
                              "pos": "명사",
                              "sense": [{"definition": "줄기나 가지가 목질로 된 여러해살이 식물."}]
                            }
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThat(dictionaryService.findNoun("나무")).map(DictionaryEntry::dictionaryCode).contains("404765");
    }

    @Test
    @DisplayName("findNoun - null이나 빈 문자열은 사전 API를 부르지 않고 빈 Optional이다")
    void t9() {
        assertThat(dictionaryService.findNoun(null)).isEmpty();
        assertThat(dictionaryService.findNoun("")).isEmpty();
        server.verify();
    }

    @Test
    @DisplayName("사전 서버가 5xx로 응답하면 503-1")
    void t10() {
        server.expect(method(HttpMethod.GET)).andRespond(withServerError());

        assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("503-1 : ");
    }

    @Test
    @DisplayName("사전 API가 오류 본문(예: 등록되지 않은 키)을 돌려주면 503-1")
    void t11() {
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"error\": {\"error_code\": \"020\", \"message\": \"Unregistered key\"}}",
                        MediaType.APPLICATION_JSON
                ));

        assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("503-1 : ");
    }

    @Test
    @DisplayName("사전 API 응답이 JSON이 아니면 503-1")
    void t12() {
        server.expect(method(HttpMethod.GET))
                .andRespond(withSuccess("<html>점검 중입니다</html>", MediaType.TEXT_HTML));

        assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("503-1 : ");
    }

    @Test
    @DisplayName("findNounsStartingWith - 시작 검색으로 명사를 받아 저장하고, 쓸 수 없는 표제어는 뺀다")
    void t13() {
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(queryContains(
                        "q=늑", "advanced=y", "method=start", "type1=word", "pos=1", "letter_s=2", "num=10"
                ))
                .andRespond(withSuccess(
                        searchResult(
                                item("910001", "늑대", "명사", "갯과의 포유류."),
                                item("910002", "늑-골", "명사", "가슴을 구성하는 뼈."),
                                item("910003", "늑", "명사", "한 글자라서 받지 않는 항목."),
                                item("910004", "늑장", "부사", "명사가 아니라서 받지 않는 항목.")
                        ),
                        MediaType.APPLICATION_JSON
                ));

        List<DictionaryEntry> found = dictionaryService.findNounsStartingWith('늑');

        assertThat(found).extracting(DictionaryEntry::name).contains("늑대", "늑골").doesNotContain("늑", "늑장");
        assertThat(wordRepository.findByDictionaryCodeIn(List.of("910001", "910002", "910003", "910004")))
                .extracting(Word::getName)
                .containsExactlyInAnyOrder("늑대", "늑골");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 같은 글자를 다시 물으면 사전 API를 부르지 않고, DB에 쌓인 단어도 함께 돌려준다")
    void t14() {
        // 사용자가 낸 단어처럼, 사전 API의 시작 검색 결과에는 없지만 DB에 이미 있는 단어
        wordRepository.save(new Word("920001", "늑막", "가슴막의 전 용어.", "명사"));

        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(item("910001", "늑대", "명사", "갯과의 포유류.")),
                        MediaType.APPLICATION_JSON
                ));

        List<DictionaryEntry> first = dictionaryService.findNounsStartingWith('늑');
        List<DictionaryEntry> second = dictionaryService.findNounsStartingWith('늑');

        assertThat(first).extracting(DictionaryEntry::name).contains("늑대", "늑막");
        assertThat(second).isEqualTo(first);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 사전 API가 실패하면 503-1이고, 다음 요청에서 다시 시도한다")
    void t15() {
        server.expect(ExpectedCount.once(), method(HttpMethod.GET)).andRespond(withServerError());
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(item("910001", "늑대", "명사", "갯과의 포유류.")),
                        MediaType.APPLICATION_JSON
                ));

        assertThatThrownBy(() -> dictionaryService.findNounsStartingWith('늑'))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("503-1 : ");

        // 실패한 글자를 "받아 왔다"고 기억하면, 서버를 다시 띄울 때까지 그 글자로는 봇이 단어를 찾지 못한다.
        assertThat(dictionaryService.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).contains("늑대");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 결과가 한 쪽을 넘으면 무작위로 한 쪽을 더 받고, 글자가 같은 단어는 하나만 저장한다")
    void t16() {
        // 전체 20개 = 한 쪽에 10개씩 2쪽. 첫 쪽을 받은 뒤 남은 2쪽을 더 요청해야 한다.
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> assertThat(request.getURI().getQuery()).doesNotContain("start="))
                .andRespond(withSuccess(
                        searchResult(20,
                                item("930001", "늑대", "명사", "갯과의 포유류."),
                                item("930002", "늑대", "명사", "글자가 같은 다른 뜻의 단어.")
                        ),
                        MediaType.APPLICATION_JSON
                ));
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> assertThat(request.getURI().getQuery()).contains("start=2"))
                .andRespond(withSuccess(
                        searchResult(20, item("930003", "늑골", "명사", "가슴을 구성하는 뼈.")),
                        MediaType.APPLICATION_JSON
                ));

        List<DictionaryEntry> found = dictionaryService.findNounsStartingWith('늑');

        assertThat(found).extracting(DictionaryEntry::name).contains("늑대", "늑골");
        // 동음이의어를 모두 저장하면 봇이 무작위로 고를 때 그 글자가 더 자주 뽑힌다.
        assertThat(wordRepository.findByDictionaryCodeIn(List.of("930001", "930002", "930003")))
                .extracting(Word::getDictionaryCode)
                .containsExactlyInAnyOrder("930001", "930003");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 그 글자로 시작하는 단어가 없으면(빈 본문) 빈 리스트다")
    void t17() {
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        // "늄"으로 시작하는 단어를 DB에 넣은 적이 없으므로 결과가 비어 있다.
        assertThat(dictionaryService.findNounsStartingWith('늄')).isEmpty();
    }

    @Test
    @DisplayName("findNounsStartingWith - DB에 그 글자로 시작하는 단어가 충분하면 사전 API를 부르지 않는다")
    void t18() {
        // 서버를 다시 띄워 "이미 받아 온 글자" 기억이 비워져도, DB에 쌓인 단어가 있으면 다시 받지 않는다.
        for (int i = 0; i < 30; i++) {
            wordRepository.save(new Word("94000" + i, "늑" + (char) ('가' + i) + "대", "테스트용 단어.", "명사", "일반어", ""));
        }

        // 기대한 요청이 없으므로, 요청이 하나라도 나가면 테스트가 실패한다.
        assertThat(dictionaryService.findNounsStartingWith('늑')).hasSizeGreaterThanOrEqualTo(30);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 범주와 전문 분야를 저장하고, 범주 없이 저장돼 있던 단어는 다시 받아 채운다")
    void t19() {
        // 범주를 저장하기 전에 쌓인 단어
        wordRepository.save(new Word("950001", "늪지", "늪이 많은 땅.", "명사"));

        String specialtyItem = """
                {
                  "target_code": "950002",
                  "word": "늪가스",
                  "pos": "명사",
                  "sense": {"definition": "늪에서 나는 가스.", "type": "일반어", "cat": "화학"}
                }
                """;

        // 범주를 아는 단어가 모자라므로 사전 API를 부른다.
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(item("950001", "늪지", "명사", "늪이 많은 땅."), specialtyItem),
                        MediaType.APPLICATION_JSON
                ));

        List<DictionaryEntry> entries = dictionaryService.findNounsStartingWith('늪');

        assertThat(entries).extracting(DictionaryEntry::name, DictionaryEntry::category, DictionaryEntry::specialty, DictionaryEntry::isEasy)
                .containsExactlyInAnyOrder(
                        tuple("늪지", "일반어", "", true),
                        tuple("늪가스", "일반어", "화학", false)
                );
        assertThat(wordRepository.findByDictionaryCode("950001")).get().extracting(Word::getCategory).isEqualTo("일반어");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 무작위 쪽은 응답을 기다리지 않고 뒤에서 받는다. 응답에는 첫 쪽 단어만 있고, 뒤에서 받은 뒤에는 무작위 쪽 단어도 저장된다")
    void t20() {
        List<Runnable> queued = new ArrayList<>();
        StdictDictionaryService deferring = dictionaryDeferringTo(queued);

        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> assertThat(request.getURI().getQuery()).doesNotContain("start="))
                .andRespond(withSuccess(
                        searchResult(20, item("960001", "늑대", "명사", "갯과의 포유류.")),
                        MediaType.APPLICATION_JSON
                ));
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> assertThat(request.getURI().getQuery()).contains("start=2"))
                .andRespond(withSuccess(
                        searchResult(20,
                                item("960002", "늑골", "명사", "가슴을 구성하는 뼈."),
                                // 첫 쪽에 이미 있는 글자의 다른 뜻. 따로 저장하면 봇이 이 단어를 더 자주 고른다.
                                item("960003", "늑대", "명사", "글자가 같은 다른 뜻의 단어.")
                        ),
                        MediaType.APPLICATION_JSON
                ));

        // 응답 시점: 무작위 쪽은 아직 받지 않았다.
        assertThat(deferring.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).containsExactly("늑대");
        assertThat(queued).hasSize(1);

        // 뒤에서 받기
        queued.forEach(Runnable::run);

        assertThat(wordRepository.findByDictionaryCodeIn(List.of("960001", "960002", "960003")))
                .extracting(Word::getDictionaryCode)
                .containsExactlyInAnyOrder("960001", "960002");
        // 같은 글자를 다시 물으면 사전을 부르지 않고(위의 두 번만 허용), 뒤에서 저장한 단어까지 돌려준다.
        assertThat(deferring.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).contains("늑대", "늑골");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 뒤에서 무작위 쪽을 받다가 실패해도 예외를 던지지 않고, 첫 쪽 후보는 그대로 쓴다")
    void t21() {
        List<Runnable> queued = new ArrayList<>();
        StdictDictionaryService deferring = dictionaryDeferringTo(queued);

        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(20, item("970001", "늑대", "명사", "갯과의 포유류.")),
                        MediaType.APPLICATION_JSON
                ));
        server.expect(ExpectedCount.once(), method(HttpMethod.GET)).andRespond(withServerError());

        assertThat(deferring.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).containsExactly("늑대");

        // 결과를 기다리는 쪽이 없으므로, 여기서 예외가 나가면 아무도 받지 못하고 사라진다.
        queued.forEach(Runnable::run);

        // 첫 쪽은 받았으므로 다시 묻지 않는다. (사전 요청이 더 나가면 server.verify가 실패한다)
        assertThat(deferring.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).containsExactly("늑대");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 뒤에서 받은 무작위 쪽에 범주 없이 저장돼 있던 단어가 있으면 범주를 채운다")
    void t22() {
        List<Runnable> queued = new ArrayList<>();
        StdictDictionaryService deferring = dictionaryDeferringTo(queued);
        // 범주를 저장하기 전에 쌓인 단어. 무작위 쪽에 같은 번호로 다시 온다.
        wordRepository.save(new Word("980002", "늑골", "가슴을 구성하는 뼈.", "명사"));

        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(20, item("980001", "늑대", "명사", "갯과의 포유류.")),
                        MediaType.APPLICATION_JSON
                ));
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(
                        searchResult(20, item("980002", "늑골", "명사", "가슴을 구성하는 뼈.")),
                        MediaType.APPLICATION_JSON
                ));

        deferring.findNounsStartingWith('늑');
        queued.forEach(Runnable::run);

        // 이름이 DB에 이미 있어도 번호가 같으면 같은 단어다. 거르지 않고 넘겨야 범주가 채워진다.
        // (범주를 모르면 쉬움 난이도의 봇이 이 단어를 쉬운 후보로 고르지 못한다)
        assertThat(wordRepository.findByDictionaryCode("980002")).get().extracting(Word::getCategory).isEqualTo("일반어");
        server.verify();
    }

    /**
     * "력"·"역" 첫 쪽 응답을 차례로 기다리는 가짜 사전 서버를 준비한다. 결과가 한 쪽뿐이라 무작위 쪽은 없다.
     */
    private void expectRyeokAndYeokFirstPages() {
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> assertThat(request.getURI().getQuery()).contains("q=력&"))
                .andRespond(withSuccess(searchResult(item("990001", "력사", "명사", "테스트용 단어.")), MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> assertThat(request.getURI().getQuery()).contains("q=역&"))
                .andRespond(withSuccess(searchResult(item("990002", "역사", "명사", "테스트용 단어.")), MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("findNounsStartingWithAny - 글자가 둘이면 글자마다 실행기에 맡기고, 결과는 글자 순서대로 이어 붙인다")
    // 트랜잭션 안에서는 동시에 찾지 않으므로(차례로 찾음), 이 테스트는 실제 단어 제출처럼 트랜잭션 밖에서 돌린다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void t23() {
        // 실제 동시 실행 대신, 실행기에 몇 번 맡겼는지 센 뒤 같은 스레드에서 실행한다.
        // 다른 스레드에서 저장하면 테스트 트랜잭션 밖이라 롤백되지 않고 다른 테스트에 단어가 남는다.
        AtomicInteger submitted = new AtomicInteger();
        Executor counting = task -> {
            submitted.incrementAndGet();
            task.run();
        };
        StdictDictionaryService parallel = new StdictDictionaryService(restClient, API_KEY, wordRepository, objectMapper, counting);
        expectRyeokAndYeokFirstPages();

        List<DictionaryEntry> found = parallel.findNounsStartingWithAny(List.of('력', '역'));

        assertThat(found).extracting(DictionaryEntry::name).containsExactly("력사", "역사");
        assertThat(submitted).hasValue(2);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWithAny - 글자가 하나면 실행기에 맡기지 않고 부른 스레드에서 찾는다")
    void t24() {
        AtomicInteger submitted = new AtomicInteger();
        StdictDictionaryService parallel = new StdictDictionaryService(restClient, API_KEY, wordRepository, objectMapper, task -> {
            submitted.incrementAndGet();
            task.run();
        });
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(searchResult(item("990003", "사과", "명사", "테스트용 단어.")), MediaType.APPLICATION_JSON));

        assertThat(parallel.findNounsStartingWithAny(List.of('사'))).extracting(DictionaryEntry::name).containsExactly("사과");
        assertThat(submitted).hasValue(0);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWithAny - 한 글자라도 사전 API가 실패하면 감싼 예외가 아니라 503-1을 그대로 던진다")
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // 동시에 찾는 경로(join)를 타게 트랜잭션 밖에서 돌린다
    void t25() {
        server.expect(ExpectedCount.once(), method(HttpMethod.GET)).andRespond(withServerError());
        server.expect(ExpectedCount.manyTimes(), method(HttpMethod.GET))
                .andRespond(withSuccess(searchResult(item("990002", "역사", "명사", "테스트용 단어.")), MediaType.APPLICATION_JSON));

        // CompletionException으로 감싼 채 나가면 화면에는 503-1(사전 장애) 대신 500이 간다.
        assertThatThrownBy(() -> dictionaryService.findNounsStartingWithAny(List.of('력', '역')))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("503-1 : ");
    }

    @Test
    @DisplayName("실행기가 닫혀 있으면(서버 종료 중) 글자별 검색은 부른 스레드에서 하고, 무작위 쪽은 건너뛴다")
    @Transactional(propagation = Propagation.NOT_SUPPORTED) // 동시에 찾는 경로(실행기에 맡기기)를 타게 트랜잭션 밖에서 돌린다
    void t26() {
        Executor closed = task -> {
            throw new RejectedExecutionException("닫힌 실행기");
        };
        StdictDictionaryService closing = new StdictDictionaryService(restClient, API_KEY, wordRepository, objectMapper, closed);

        // MockRestServiceServer는 요청이 나간 뒤에는 기대를 더 넣을 수 없어서, 세 요청을 먼저 모두 준비한다.
        expectRyeokAndYeokFirstPages();
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(searchResult(25, item("990004", "늑대", "명사", "갯과의 포유류.")), MediaType.APPLICATION_JSON));

        // 글자별 검색: 결과가 꼭 필요하므로 부른 스레드에서 찾는다.
        assertThat(closing.findNounsStartingWithAny(List.of('력', '역'))).extracting(DictionaryEntry::name)
                .containsExactly("력사", "역사");

        // 무작위 쪽: 없어도 되는 작업이라 요청을 실패시키지 않고 첫 쪽만 돌려준다. (무작위 쪽 요청이 나가면 verify가 실패한다)
        assertThat(closing.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).containsExactly("늑대");
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWithAny - 트랜잭션 안에서 불리면 실행기에 맡기지 않고 차례로 찾는다")
    void t27() {
        // 이 클래스의 테스트는 기본으로 트랜잭션 안에서 돈다. (클래스의 @Transactional)
        AtomicInteger submitted = new AtomicInteger();
        StdictDictionaryService parallel = new StdictDictionaryService(restClient, API_KEY, wordRepository, objectMapper, task -> {
            submitted.incrementAndGet();
            task.run();
        });
        expectRyeokAndYeokFirstPages();

        assertThat(parallel.findNounsStartingWithAny(List.of('력', '역'))).extracting(DictionaryEntry::name)
                .containsExactly("력사", "역사");
        // 다른 스레드에 맡기면 부른 쪽 트랜잭션 밖에서 저장돼, 부른 쪽이 롤백돼도 단어가 남는다.
        assertThat(submitted).hasValue(0);
        server.verify();
    }

    /**
     * 요청 주소에서 쪽 번호(start)를 꺼낸다. 첫 쪽 요청에는 start가 없으므로 무작위 쪽 요청에만 쓴다.
     */
    private static int pageOf(ClientHttpRequest request) {
        Matcher matcher = Pattern.compile("start=([0-9]+)").matcher(request.getURI().getQuery());
        assertThat(matcher.find()).as("쪽 번호가 있는 요청").isTrue();

        return Integer.parseInt(matcher.group(1));
    }

    @Test
    @DisplayName("findNounsStartingWith - 결과가 많으면 서로 다른 무작위 쪽 4개를 더 받는다")
    void t28() {
        List<Integer> pages = new ArrayList<>();
        // 전체 1,000개 = 100쪽
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(searchResult(1000, item("991001", "늑대", "명사", "갯과의 포유류.")), MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.times(4), method(HttpMethod.GET))
                .andExpect(request -> pages.add(pageOf(request)))
                .andRespond(withSuccess(searchResult(1000), MediaType.APPLICATION_JSON));

        dictionaryService.findNounsStartingWith('늑');

        // 첫 쪽은 이미 받았으므로 2쪽부터 100쪽 사이여야 한다.
        assertThat(pages).hasSize(4).doesNotHaveDuplicates().allMatch(page -> page >= 2 && page <= 100);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 남은 쪽이 4개보다 적으면 남은 쪽만 받고, 한 쪽이 실패해도 다음 쪽을 받는다")
    @Timeout(10) // 남은 쪽보다 많이 뽑으려 하면 끝나지 않는다. 테스트가 멈춰 있지 않고 실패하게 한다.
    void t29() {
        List<Integer> pages = new ArrayList<>();
        // 전체 25개 = 3쪽. 남은 쪽은 2쪽과 3쪽뿐이다.
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess(searchResult(25, item("992001", "늑대", "명사", "갯과의 포유류.")), MediaType.APPLICATION_JSON));
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> pages.add(pageOf(request)))
                .andRespond(withServerError());
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andExpect(request -> pages.add(pageOf(request)))
                .andRespond(withSuccess(searchResult(25, item("992002", "늑골", "명사", "가슴을 구성하는 뼈.")), MediaType.APPLICATION_JSON));

        assertThat(dictionaryService.findNounsStartingWith('늑')).extracting(DictionaryEntry::name).contains("늑대", "늑골");
        assertThat(pages).containsExactlyInAnyOrder(2, 3);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - DB에 29개면 기준(30개)에 못 미치므로 사전 API를 한 번 부른다")
    void t30() {
        saveCandidates(29);
        server.expect(ExpectedCount.once(), method(HttpMethod.GET))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        assertThat(dictionaryService.findNounsStartingWith('늑')).hasSizeGreaterThanOrEqualTo(29);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 사전이 장애여도 DB에 10개가 있으면 그 단어로 답하고, 다음 요청에서 다시 시도한다")
    void t31() {
        saveCandidates(10);
        // 두 번 모두 요청이 나가야 한다. 실패한 글자를 "이미 받은 글자"로 기억하면 두 번째 요청이 나가지 않는다.
        server.expect(ExpectedCount.twice(), method(HttpMethod.GET)).andRespond(withServerError());

        assertThat(dictionaryService.findNounsStartingWith('늑')).hasSizeGreaterThanOrEqualTo(10);
        assertThat(dictionaryService.findNounsStartingWith('늑')).hasSizeGreaterThanOrEqualTo(10);
        server.verify();
    }

    @Test
    @DisplayName("findNounsStartingWith - 사전이 장애이고 DB에 9개뿐이면 503-1이다")
    void t32() {
        saveCandidates(9);
        server.expect(ExpectedCount.once(), method(HttpMethod.GET)).andRespond(withServerError());

        assertThatThrownBy(() -> dictionaryService.findNounsStartingWith('늑'))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("503-1");
    }

    /** "늑"으로 시작하고 범주가 있는 단어를 count개 저장한다. */
    private void saveCandidates(int count) {
        for (int i = 0; i < count; i++) {
            wordRepository.save(new Word("96000" + i, "늑" + (char) ('가' + i) + "대", "테스트용 단어.", "명사", "일반어", ""));
        }
    }
}
