package com.back.domain.game.gameTurn.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.repository.GameTurnRepository;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import com.back.domain.word.word.service.BotWordSelector;
import com.back.global.exception.ServiceException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 단어 제출의 트랜잭션 동작을 확인한다: 중간에 실패하면 전부 되돌려지는지, 동시에 온 요청이 차례로 처리되는지.
 * <p>
 * 요청마다 트랜잭션이 실제로 커밋·롤백되어야 의미가 있는 검사라서, 이 클래스는 @Transactional(테스트 후 롤백)을 쓰지 않는다.
 * @Transactional을 붙이면 요청이 테스트의 트랜잭션에 참여해서, 실패해도 롤백이 일어나지 않고 행 잠금도 걸리지 않는다.
 * 대신 테스트가 만든 대전·턴·단어를 끝난 뒤 직접 지운다.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
// 개발자 PC의 .env에 사전 API 키가 있어도 가짜 사전으로 검사하도록 값을 비운다.
@TestPropertySource(properties = "custom.dictionary.apiKey=")
public class GameTurnTransactionTest {
    private static final String GUEST_TOKEN = "guest-token-turn-tx";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private GameTurnService gameTurnService;
    @Autowired
    private GameRepository gameRepository;
    @Autowired
    private GameTurnRepository gameTurnRepository;
    @Autowired
    private WordRepository wordRepository;
    @Autowired
    private TransactionTemplate transactionTemplate;
    // 실제 빈을 감싼 스파이. 평소에는 원래대로 동작하고, t1에서만 봇 단계가 실패하게 바꿔 끼운다.
    @MockitoSpyBean
    private BotWordSelector botWordSelector;

    private final List<Long> createdGameIds = new ArrayList<>();
    // 테스트 전에 있던 단어. 끝난 뒤 이 밖의 단어(테스트가 커밋한 단어)만 지운다.
    private final Set<Long> wordIdsBefore = new HashSet<>();

    @BeforeEach
    void rememberWords() {
        wordRepository.findAll().forEach(word -> wordIdsBefore.add(word.getId()));
    }

    @AfterEach
    void cleanUp() {
        transactionTemplate.executeWithoutResult(status -> {
            // 턴이 대전과 단어를 참조하므로 턴 → 대전 → 단어 순서로 지운다.
            for (Long gameId : createdGameIds) {
                Game game = gameRepository.findById(gameId).get();
                gameTurnRepository.deleteAll(gameService.findTurns(game));
                gameRepository.delete(game);
            }

            wordRepository.deleteAll(
                    wordRepository.findAll().stream()
                            .filter(word -> !wordIdsBefore.contains(word.getId()))
                            .toList()
            );
        });
        createdGameIds.clear();
        wordIdsBefore.clear();
    }

    /**
     * 게스트 대전을 만들어 커밋한다. 다른 트랜잭션(요청)에서 보여야 하므로 바로 커밋한다.
     */
    private Game newCommittedGame() {
        Game game = transactionTemplate.execute(status -> gameService.startForGuest(GUEST_TOKEN));
        createdGameIds.add(game.getId());

        return game;
    }

    /**
     * 이 대전에 저장된 턴의 단어들 (턴 번호 순서).
     */
    private List<String> turnNames(Game game) {
        return transactionTemplate.execute(status ->
                gameService.findTurns(game).stream()
                        .map(GameTurn::getWord)
                        .map(Word::getName)
                        .toList()
        );
    }

    @Test
    @DisplayName("사용자 턴을 저장한 뒤 봇 단계에서 실패하면 사용자 턴과 새로 저장한 단어까지 되돌려진다")
    void t1() throws Exception {
        Game game = newCommittedGame();

        // 규칙 검증과 사용자 턴 저장은 통과하고, 그 다음 단계에서 실패하게 만든다.
        doThrow(new IllegalStateException("봇 단계 실패 (테스트)"))
                .when(botWordSelector).selectOrFinish(any(Game.class));

        // 처리하지 못한 예외는 GlobalExceptionHandler의 전체 처리기가 500-1로 바꿔 응답한다.
        mvc.perform(
                        post("/api/v1/games/" + game.getId() + "/turns")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\": \"사과\"}")
                                .cookie(new Cookie("guestToken", GUEST_TOKEN))
                )
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.resultCode").value("500-1"));

        // 제출 전체가 한 트랜잭션이라, 뒤 단계가 실패하면 앞에서 저장한 사용자 턴도 함께 롤백된다.
        assertThat(turnNames(game)).isEmpty();
        // 사용자 턴을 위해 저장했던 Word도 함께 되돌려진다.
        assertThat(wordRepository.findAll())
                .extracting(Word::getId)
                .allMatch(wordIdsBefore::contains);
        // 대전은 그대로 진행 중이다.
        assertThat(gameRepository.findById(game.getId()).get().isFinished()).isFalse();
    }

    @Test
    @DisplayName("같은 대전에 같은 단어 제출이 동시에 두 번 오면 하나만 성공하고 턴은 한 쌍만 저장된다")
    void t2() throws Exception {
        Game game = newCommittedGame();

        // 컨트롤러와 같은 순서로 처리한다: 대전 행 잠금 → 제출. 결과는 resultCode로 돌려준다.
        Callable<String> submit = () -> {
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    Game locked = gameService.findOwnedByIdForUpdate(game.getId(), null, GUEST_TOKEN);
                    gameTurnService.submit(locked, "사과");
                });

                return "201-1";
            } catch (ServiceException e) {
                return e.getRsData().resultCode();
            }
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<String> resultCodes = new ArrayList<>();

        try {
            List<Future<String>> futures = new ArrayList<>();

            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    // 두 작업이 같은 순간에 출발하도록 신호를 기다린다.
                    start.await();
                    return submit.call();
                }));
            }

            start.countDown();

            for (Future<String> future : futures) {
                resultCodes.add(future.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        // 먼저 잠근 요청이 "사과"와 봇의 "과자"를 저장한다.
        // 기다렸던 요청은 잠금이 풀린 뒤 바뀐 상태(마지막 단어 "과자")를 보고 앞 글자 불일치(400-2)로 거절된다.
        // 잠금이 없으면 둘 다 검증을 통과해 같은 턴 번호를 저장하려다 유니크 제약에서 깨진다.
        assertThat(resultCodes).containsExactlyInAnyOrder("201-1", "400-2");
        assertThat(turnNames(game)).containsExactly("사과", "과자");
    }
}
