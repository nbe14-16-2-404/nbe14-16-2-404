package com.back.domain.game.gameTurn.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.game.game.service.GameService;
import com.back.domain.word.word.service.DictionaryService;
import com.back.global.exception.ServiceException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 단어 제출이 서버 쪽 오류로 취소되면 이번 턴 시간을 새로 주는지 확인한다.
 * 시간을 다시 잡는 일은 제출 트랜잭션이 롤백된 뒤 새 트랜잭션에서 하므로, 요청마다 트랜잭션이 실제로 끝나야 한다.
 * 그래서 이 클래스는 @Transactional(테스트 후 롤백)을 쓰지 않고, 만든 대전을 테스트가 끝난 뒤 직접 지운다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
public class GameTurnTimeRestartTest {
    private static final String GUEST_TOKEN = "guest-token-time-restart";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private GameRepository gameRepository;
    @Autowired
    private TransactionTemplate transactionTemplate;

    // 사전을 가짜로 바꿔, 사전 서버 장애(503-1)와 사전에 없는 단어(400-5)를 마음대로 만든다.
    @MockitoBean
    private DictionaryService dictionaryService;

    private final List<Long> createdGameIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        transactionTemplate.executeWithoutResult(status -> gameRepository.deleteAllById(createdGameIds));
        createdGameIds.clear();
    }

    // 이번 턴이 15초 전에 시작된 게스트 대전을 만들어 저장한다.
    private long newGuestGameStarted15SecondsAgo() {
        Game game = gameService.startForGuest(GUEST_TOKEN);
        createdGameIds.add(game.getId());

        transactionTemplate.executeWithoutResult(status -> {
            Game saved = gameRepository.findById(game.getId()).get();
            ReflectionTestUtils.setField(saved, "turnStartedAt", LocalDateTime.now().minusSeconds(15));
        });

        return game.getId();
    }

    // 남은 시간을 초로 올림해서 돌려준다. (밀리초는 테스트가 도는 동안 조금씩 줄어 정확히 비교하기 어렵다)
    private long remainingSeconds(long gameId) {
        long millis = transactionTemplate.execute(status ->
                gameRepository.findById(gameId).get().getRemainingMillis(LocalDateTime.now())
        );

        return (millis + 999) / 1000;
    }

    private ResultActions submit(long gameId, String name) throws Exception {
        return mvc
                .perform(
                        post("/api/v1/games/" + gameId + "/turns")
                                .cookie(new Cookie("guestToken", GUEST_TOKEN))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\": \"%s\"}".formatted(name))
                )
                .andDo(print());
    }

    @Test
    @DisplayName("사전 서버 장애(503-1)로 제출이 취소되면 이번 턴 시간을 새로 준다 (20초)")
    void t1() throws Exception {
        long gameId = newGuestGameStarted15SecondsAgo();
        assertThat(remainingSeconds(gameId)).isEqualTo(5L);

        given(dictionaryService.findNoun(anyString()))
                .willThrow(new ServiceException("503-1", "사전 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요."));

        submit(gameId, "사과")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.resultCode").value("503-1"));

        assertThat(remainingSeconds(gameId)).isEqualTo(20L);
    }

    @Test
    @DisplayName("규칙 위반(400-5)으로 거절되면 시간을 새로 주지 않는다")
    void t2() throws Exception {
        long gameId = newGuestGameStarted15SecondsAgo();

        // 사전에 없는 단어
        given(dictionaryService.findNoun(anyString())).willReturn(Optional.empty());

        submit(gameId, "사과")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-5"));

        assertThat(remainingSeconds(gameId)).isEqualTo(5L);
    }

    @Test
    @DisplayName("503이 아닌 서버 오류(처리하지 못한 예외, 500)로 취소되면 시간을 새로 주지 않는다")
    void t3() throws Exception {
        long gameId = newGuestGameStarted15SecondsAgo();

        // 특정 입력에서 나는 버그를 흉내 낸다. 이런 오류로 시간을 새로 주면 같은 입력을 되풀이해 시간을 끝없이 늘릴 수 있다.
        given(dictionaryService.findNoun(anyString())).willThrow(new IllegalStateException("예상하지 못한 오류"));

        submit(gameId, "사과")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.resultCode").value("500-1"));

        assertThat(remainingSeconds(gameId)).isEqualTo(5L);
    }

    @Test
    @DisplayName("시간을 다시 잡기 전에 대전이 이미 끝났으면 그대로 둔다")
    void t4() {
        long gameId = newGuestGameStarted15SecondsAgo();

        // 제출이 롤백된 뒤 시간을 다시 잡기 직전에 다른 요청(기권 등)이 대전을 끝낸 상황
        transactionTemplate.executeWithoutResult(status -> gameService.surrender(gameRepository.findById(gameId).get()));

        LocalDateTime before = transactionTemplate.execute(status -> gameRepository.findById(gameId).get().getTurnStartedAt());

        gameService.restartTurnInNewTransaction(gameId);

        LocalDateTime after = transactionTemplate.execute(status -> gameRepository.findById(gameId).get().getTurnStartedAt());

        assertThat(after).isEqualTo(before);
    }
}
