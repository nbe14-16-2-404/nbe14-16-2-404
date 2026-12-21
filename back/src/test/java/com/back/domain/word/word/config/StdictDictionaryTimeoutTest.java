package com.back.domain.word.word.config;

import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.StdictDictionaryService;
import com.back.global.exception.ServiceException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 사전 서버에 연결할 수 없거나 응답이 늦을 때 503-1로 끝나는지 확인한다.
 * <p>
 * DictionaryConfig가 만드는 실제 HTTP 클라이언트를 쓴다. 가짜 응답(MockRestServiceServer)은 네트워크를 건너뛰어서
 * 제한 시간이 걸려 있는지 확인할 수 없기 때문이다. 스프링은 띄우지 않고, 테스트가 느려지지 않게 제한 시간을 짧게 준다.
 */
public class StdictDictionaryTimeoutTest {
    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(300);
    // 가짜 서버가 응답을 미루는 시간. 제한 시간보다 충분히 길어야 한다.
    private static final long SERVER_DELAY_MILLIS = 3_000;

    /**
     * 주어진 주소를 부르는 실제 사전을 만든다.
     * 저장소는 "DB에 그 단어가 없다"고만 답하는 가짜를 쓴다. 그래야 사전 서버까지 요청이 나간다.
     */
    private static StdictDictionaryService dictionaryService(String searchUrl) {
        return new StdictDictionaryService(
                DictionaryConfig.createRestClient(searchUrl, SHORT_TIMEOUT, SHORT_TIMEOUT),
                "test-key",
                Mockito.mock(WordRepository.class),
                new ObjectMapper()
        );
    }

    /**
     * 지금 아무도 쓰지 않는 포트 번호. 잠깐 열었다 닫아서 알아낸다.
     */
    private static int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @Test
    @DisplayName("사전 서버에 연결할 수 없으면 503-1")
    void t1() throws IOException {
        StdictDictionaryService dictionaryService =
                dictionaryService("http://localhost:" + unusedPort() + "/api/search.do");

        assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                .isInstanceOf(ServiceException.class)
                .hasMessageStartingWith("503-1 : ");
    }

    @Test
    @DisplayName("사전 서버가 제한 시간 안에 응답하지 않으면 기다리지 않고 503-1")
    void t2() throws IOException {
        // 연결은 받지만 응답을 한참 뒤에 주는 서버
        HttpServer slowServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        slowServer.createContext("/api/search.do", exchange -> {
            try {
                Thread.sleep(SERVER_DELAY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            byte[] body = "{\"channel\": {\"total\": 0}}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        slowServer.start();

        try {
            StdictDictionaryService dictionaryService =
                    dictionaryService("http://localhost:" + slowServer.getAddress().getPort() + "/api/search.do");

            long startedAt = System.currentTimeMillis();

            assertThatThrownBy(() -> dictionaryService.findNoun("나무"))
                    .isInstanceOf(ServiceException.class)
                    .hasMessageStartingWith("503-1 : ");

            // 제한 시간이 걸려 있지 않으면 서버가 응답할 때까지 기다렸다가 "결과 없음"으로 끝나서, 위 검증부터 실패한다.
            // 여기서는 실제로 일찍 끝났는지까지 본다.
            assertThat(System.currentTimeMillis() - startedAt).isLessThan(SERVER_DELAY_MILLIS);
        } finally {
            slowServer.stop(0);
        }
    }
}
