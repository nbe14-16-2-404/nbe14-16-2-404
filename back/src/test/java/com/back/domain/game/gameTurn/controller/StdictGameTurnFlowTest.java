package com.back.domain.game.gameTurn.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.StdictDictionaryService;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.oneOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 사전 API 키가 있을 때의 전체 흐름을 확인한다: 단어 제출 API → 규칙 검증 → 실제 사전 구현 → 봇 응답.
 * <p>
 * 진짜 사전 서버 대신, 이 테스트가 띄운 작은 HTTP 서버를 사전 주소로 넣는다.
 * StdictDictionaryServiceTest는 사전 구현만 따로 보고, 여기서는 스프링이 그 구현을 골라 끼운 상태로
 * 요청 하나가 끝까지 처리되는지(트랜잭션 안에서 단어가 저장되고 봇이 그 단어를 쓰는지)를 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional // 테스트가 끝나면 롤백해서 대전·턴·단어가 남지 않게 한다
public class StdictGameTurnFlowTest {
    private static final String GUEST_TOKEN = "guest-token-stdict-flow";

    // 가짜 사전 서버가 받은 요청 수. 캐시 덕분에 다시 부르지 않는지 확인하는 데 쓴다.
    private static final AtomicInteger requestCount = new AtomicInteger();
    private static final HttpServer dictionaryServer = startDictionaryServer();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private DictionaryService dictionaryService;
    @Autowired
    private WordRepository wordRepository;

    /**
     * 스프링이 뜨기 전에 사전 키와 주소를 넣는다. 포트는 실행할 때마다 달라서 고정 값으로 적을 수 없다.
     */
    @DynamicPropertySource
    static void dictionaryProperties(DynamicPropertyRegistry registry) {
        registry.add("custom.dictionary.apiKey", () -> "test-key");
        registry.add("custom.dictionary.searchUrl",
                () -> "http://localhost:" + dictionaryServer.getAddress().getPort() + "/api/search.do");
    }

    @AfterAll
    static void stopDictionaryServer() {
        dictionaryServer.stop(0);
    }

    /**
     * 가짜 사전 서버를 띄운다. 검색 조건에 따라 정해 둔 JSON을 돌려준다.
     */
    private static HttpServer startDictionaryServer() {
        try {
            // 포트 0은 "비어 있는 포트 아무거나"라는 뜻이다. 다른 프로그램과 겹치지 않는다.
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);

            server.createContext("/api/search.do", exchange -> {
                requestCount.incrementAndGet();

                String query = URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
                int statusCode = 200;
                String body;

                if (query.contains("q=장애")) {
                    // 사전 서버 장애 상황
                    statusCode = 500;
                    body = "";
                } else if (query.contains("method=start") && query.contains("q=무")) {
                    // 봇 후보: "무"로 시작하는 명사
                    body = result(
                            item("100002", "무지개", "공중의 물방울에 햇빛이 굴절되어 나타나는 일곱 빛깔의 줄."),
                            item("100003", "무-대", "노래, 춤, 연극 따위를 하기 위하여 마련된 곳.")
                    );
                } else if (query.contains("q=나무") && !query.contains("method=start")) {
                    body = result(item("100001", "나무", "줄기나 가지가 목질로 된 여러해살이 식물."));
                } else {
                    // 그 밖의 검색은 결과 없음
                    body = "{\"channel\": {\"total\": 0}}";
                }

                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(statusCode, bytes.length == 0 ? -1 : bytes.length);

                if (bytes.length > 0) {
                    exchange.getResponseBody().write(bytes);
                }

                exchange.close();
            });
            server.start();

            return server;
        } catch (IOException e) {
            throw new IllegalStateException("가짜 사전 서버를 띄우지 못했습니다.", e);
        }
    }

    private static String item(String targetCode, String word, String definition) {
        return "{\"target_code\": \"%s\", \"word\": \"%s\", \"sup_no\": \"0\", \"pos\": \"명사\", \"sense\": {\"definition\": \"%s\"}}"
                .formatted(targetCode, word, definition);
    }

    private static String result(String... items) {
        return "{\"channel\": {\"total\": %d, \"item\": [%s]}}".formatted(items.length, String.join(",", items));
    }

    private ResultActions submit(Game game, String name) throws Exception {
        return mvc.perform(
                post("/api/v1/games/" + game.getId() + "/turns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\"}".formatted(name))
                        .cookie(new Cookie("guestToken", GUEST_TOKEN))
        ).andDo(print());
    }

    @Test
    @DisplayName("사전 API 키가 있으면 실제 사전 구현이 주입된다")
    void t1() {
        assertThat(dictionaryService).isInstanceOf(StdictDictionaryService.class);
    }

    @Test
    @DisplayName("단어를 제출하면 실제 사전으로 검증하고, 봇이 사전에서 받은 단어로 잇는다. 받은 단어는 저장된다")
    void t2() throws Exception {
        Game game = gameService.startForGuest(GUEST_TOKEN);

        submit(game, "나무")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.word.name").value("나무"))
                // 표제어의 구분 기호("무-대")는 지워져서 나온다.
                .andExpect(jsonPath("$.data.botTurn.word.name").value(oneOf("무지개", "무대")));

        // 사용자 단어와 봇 후보 두 개가 모두 저장된다.
        assertThat(wordRepository.findByDictionaryCode("100001")).isPresent();
        assertThat(wordRepository.findByDictionaryCode("100002")).isPresent();
        assertThat(wordRepository.findByDictionaryCode("100003")).isPresent();

        // 같은 단어를 다시 물어도 저장된 단어에서 찾으므로 사전 서버로 요청이 나가지 않는다.
        int countAfterSubmit = requestCount.get();

        assertThat(dictionaryService.findNoun("나무")).isPresent();
        assertThat(dictionaryService.findNounsStartingWith('무')).hasSizeGreaterThanOrEqualTo(2);
        assertThat(requestCount.get()).isEqualTo(countAfterSubmit);
    }

    @Test
    @DisplayName("사전에 없는 단어는 400-5")
    void t3() throws Exception {
        Game game = gameService.startForGuest(GUEST_TOKEN);

        submit(game, "없는단어")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-5"));
    }

    @Test
    @DisplayName("사전 서버가 장애면 503-1이고 턴은 저장되지 않는다")
    void t4() throws Exception {
        Game game = gameService.startForGuest(GUEST_TOKEN);

        submit(game, "장애")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.resultCode").value("503-1"));

        assertThat(gameService.findTurns(game)).isEmpty();
    }
}
