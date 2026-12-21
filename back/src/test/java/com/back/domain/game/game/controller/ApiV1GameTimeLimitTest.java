package com.back.domain.game.game.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.controller.ApiV1GameTurnController;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.word.word.service.DictionaryService;
import com.back.domain.word.word.service.WordService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 턴 제한 시간(20초)을 확인한다: 응답의 남은 시간, 시간 초과 API, 늦게 낸 단어 거절.
 * 시간이 흐른 상황은 대전의 턴 시작 시각(turnStartedAt)을 과거로 옮겨서 만든다. 실제로 20초를 기다리지 않기 위함이다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional // 테스트가 끝나면 롤백해서 다른 테스트에 대전·턴이 남지 않게 한다
public class ApiV1GameTimeLimitTest {
    private static final String GUEST_TOKEN = "guest-token-time-limit";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private WordService wordService;
    // 실제 빈(Fake 사전)을 감싼 스파이. 평소에는 그대로 동작하고, t10에서만 사전을 기다리는 동안 시간이 흐른 상황을 만든다.
    @MockitoSpyBean
    private DictionaryService dictionaryService;

    private Game newGuestGame() {
        return gameService.startForGuest(GUEST_TOKEN);
    }

    // 이번 턴이 seconds초 전에 시작된 것으로 만든다.
    private void startedSecondsAgo(Game game, long seconds) {
        ReflectionTestUtils.setField(game, "turnStartedAt", LocalDateTime.now().minusSeconds(seconds));
    }

    // 응답의 남은 시간(밀리초)이 seconds초 근처인지. 요청을 처리하는 동안 흐른 시간만큼 조금 줄어들 수 있다.
    private static org.hamcrest.Matcher<Integer> aboutSeconds(int seconds) {
        return allOf(greaterThan(seconds * 1000 - 1000), lessThanOrEqualTo(seconds * 1000));
    }

    private void addTurn(Game game, String name, PlayerType playerType) {
        gameService.addTurn(game, wordService.findOrCreate(dictionaryService.findNoun(name).get()), playerType);
    }

    private ResultActions timeout(long gameId, String guestToken) throws Exception {
        return mvc
                .perform(
                        post("/api/v1/games/" + gameId + "/timeout")
                                .cookie(new Cookie("guestToken", guestToken))
                )
                .andDo(print());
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
    @DisplayName("대전 시작 - 첫 턴부터 제한 시간이 있어 남은 시간 20초가 나온다")
    void t1() throws Exception {
        mvc
                .perform(post("/api/v1/games"))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.remainingMillis").value(aboutSeconds(20)));
    }

    @Test
    @DisplayName("시간 초과 - 제한 시간이 지났으면 사용자 패배(TIMEOUT)로 끝나고 남은 시간은 없다")
    void t2() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 21);

        timeout(game.getId(), GUEST_TOKEN)
                .andExpect(handler().handlerType(ApiV1GameController.class))
                .andExpect(handler().methodName("timeout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("제한 시간이 지나 패배했습니다."))
                .andExpect(jsonPath("$.data.status").value("FINISHED"))
                .andExpect(jsonPath("$.data.result").value("LOSE"))
                .andExpect(jsonPath("$.data.endReason").value("TIMEOUT"))
                .andExpect(jsonPath("$.data.remainingMillis").doesNotExist());
    }

    @Test
    @DisplayName("시간 초과 - 화면 타이머가 빨라 아직 시간이 남았으면 대전은 그대로이고 남은 시간을 돌려준다")
    void t3() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 5);

        timeout(game.getId(), GUEST_TOKEN)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("아직 제한 시간이 남았습니다."))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.remainingMillis").value(aboutSeconds(15)));
    }

    @Test
    @DisplayName("시간 초과 - 이미 끝난 대전이면 400-6")
    void t4() throws Exception {
        Game game = newGuestGame();
        gameService.surrender(game);

        timeout(game.getId(), GUEST_TOKEN)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-6"));
    }

    @Test
    @DisplayName("시간 초과 - 다른 사람의 대전이면 403-2이고 대전은 그대로다")
    void t5() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 21);

        timeout(game.getId(), "other-guest-token")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("단어 제출 - 제한 시간과 여유 시간(2초)까지 지난 뒤 낸 단어는 400-7로 거절하고 턴을 저장하지 않는다")
    void t6() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 23);

        submit(game.getId(), "사과")
                .andExpect(handler().handlerType(ApiV1GameTurnController.class))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-7"))
                .andExpect(jsonPath("$.msg").value("제한 시간이 지났습니다."));

        assertThat(gameService.findTurns(game)).isEmpty();
        // 400-7은 대전을 끝내지 않는다. 끝내는 일은 timeout API가 한다.
        assertThat(game.isFinished()).isFalse();
    }

    @Test
    @DisplayName("단어 제출 - 20초를 넘겼어도 여유 시간 안에 도착한 단어는 받는다 (네트워크 지연 감안)")
    void t7() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 21);

        submit(game.getId(), "사과")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.word.name").value("사과"));
    }

    @Test
    @DisplayName("단어 제출 - 봇이 답하면 사용자의 다음 턴이 시작되어 남은 시간이 다시 20초가 된다")
    void t8() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 15);

        submit(game.getId(), "사과")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.botTurn.word.name").value("과자"))
                .andExpect(jsonPath("$.data.game.remainingMillis").value(aboutSeconds(20)));
    }

    @Test
    @DisplayName("단어 제출 - 규칙 위반(400-x)으로 거절되면 시간을 새로 주지 않는다")
    void t9() throws Exception {
        Game game = newGuestGame();
        addTurn(game, "사과", PlayerType.USER);
        addTurn(game, "과자", PlayerType.BOT);
        startedSecondsAgo(game, 15);

        // "자"로 시작하지 않아 400-2
        submit(game.getId(), "구름")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-2"));

        assertThat(game.getRemainingMillis(LocalDateTime.now())).isBetween(4_000L, 5_000L);
    }

    @Test
    @DisplayName("단어 제출 - 제때 낸 단어는 사전 응답을 기다리는 동안 제한 시간이 지나도 받는다 (시간은 제출을 받을 때 한 번만 잰다)")
    void t10() throws Exception {
        Game game = newGuestGame();
        startedSecondsAgo(game, 5);

        // 사전 조회(제출 2단계, 트랜잭션 밖) 중에 시간이 흘러 제한 시간과 여유 시간(20+2초)을 넘긴 상황을 만든다.
        // 실제 사전은 최대 약 25초가 걸릴 수 있다. 사용자는 5초 만에 냈으므로 그 대기 시간은 사용자 탓이 아니다.
        doAnswer(invocation -> {
            startedSecondsAgo(game, 30);
            return invocation.callRealMethod();
        }).when(dictionaryService).findNoun(any());

        // 누가 시간 검사를 잠근 뒤(3단계)로 옮기거나 한 번 더 하면 여기서 400-7이 나서 테스트가 깨진다. (WORD-59)
        submit(game.getId(), "사과")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.userTurn.word.name").value("사과"));
    }
}
