package com.back.domain.game.game.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.global.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 같은 대전·같은 회원에 요청이 동시에 올 때의 처리를 확인한다.
 * 요청마다 트랜잭션이 따로 커밋되어야 잠금이 의미가 있으므로, 이 클래스는 @Transactional(테스트 후 롤백)을 쓰지 않고
 * 만든 대전을 테스트가 끝난 뒤 직접 지운다.
 */
@SpringBootTest
@ActiveProfiles("test")
public class GameConcurrencyTest {
    @Autowired
    private GameService gameService;
    @Autowired
    private GameRepository gameRepository;
    @Autowired
    private MemberService memberService;
    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<Long> createdGameIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        transactionTemplate.executeWithoutResult(status -> {
            Member user1 = memberService.findByUsername("user1").get();

            createdGameIds.addAll(
                    gameRepository.findAll().stream()
                            .filter(game -> !game.isGuest() && game.getMember().getId() == user1.getId())
                            .map(Game::getId)
                            .toList()
            );
            gameRepository.deleteAllById(createdGameIds);
        });
        createdGameIds.clear();
    }

    // 두 작업을 동시에 출발시키고 결과를 모은다.
    private <T> List<Future<T>> runAtOnce(Callable<T> task1, Callable<T> task2) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<T>> futures = new ArrayList<>();

            for (Callable<T> task : List.of(task1, task2)) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }

            start.countDown();

            for (Future<T> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }

            return futures;
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("같은 대전에 기권이 동시에 두 번 오면 하나만 성공하고 나머지는 400-6")
    void t1() throws Exception {
        Game game = transactionTemplate.execute(status -> gameService.startForGuest("guest-token-concurrency"));
        createdGameIds.add(game.getId());

        Callable<String> surrender = () -> {
            try {
                transactionTemplate.executeWithoutResult(status -> {
                    Game locked = gameService.findOwnedByIdForUpdate(game.getId(), null, "guest-token-concurrency");
                    gameService.surrender(locked);
                });

                return "200-1";
            } catch (ServiceException e) {
                return e.getRsData().resultCode();
            }
        };

        List<Future<String>> results = runAtOnce(surrender, surrender);

        List<String> resultCodes = new ArrayList<>();
        for (Future<String> result : results) {
            resultCodes.add(result.get());
        }

        assertThat(resultCodes).containsExactlyInAnyOrder("200-1", "400-6");

        Game saved = gameRepository.findById(game.getId()).get();
        assertThat(saved.getStatus()).isEqualTo(GameStatus.FINISHED);
        assertThat(saved.getResult()).isEqualTo(GameResult.LOSE);
    }

    @Test
    @DisplayName("같은 회원이 대전 시작을 동시에 두 번 보내도 진행 중인 대전은 하나만 남는다")
    void t2() throws Exception {
        Callable<Long> start = () -> transactionTemplate.execute(status -> {
            Member user1 = memberService.findByUsername("user1").get();

            return gameService.startForMember(user1).getId();
        });

        runAtOnce(start, start);

        long inProgressCount = transactionTemplate.execute(status -> {
            Member user1 = memberService.findByUsername("user1").get();

            return (long) gameRepository.findByMemberAndStatus(user1, GameStatus.IN_PROGRESS).size();
        });

        assertThat(inProgressCount).isEqualTo(1);

        // 두 요청이 모두 처리됐는지: 이 회원의 대전 2개 중 1개는 기권패로 끝났어야 한다.
        List<Game> games = transactionTemplate.execute(status -> {
            Member user1 = memberService.findByUsername("user1").get();

            return gameRepository.findAll().stream()
                    .filter(game -> !game.isGuest() && game.getMember().getId() == user1.getId())
                    .toList();
        });

        assertThat(games).hasSize(2);
        assertThat(games)
                .filteredOn(Game::isFinished)
                .singleElement()
                .satisfies(game -> assertThat(game.getEndReason()).isEqualTo(GameEndReason.SURRENDER));
    }

    @Test
    @DisplayName("단어 제출이 대전을 잠그고 승리로 끝내는 동안 대전 시작이 들어와도, 승리 결과가 기권패로 덮어써지지 않는다")
    void t3() throws Exception {
        long gameId = transactionTemplate.execute(status ->
                gameService.startForMember(memberService.findByUsername("user1").get()).getId()
        );

        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            // 단어 제출 흉내: 대전을 잠그고 잠시 붙잡고 있다가, 봇이 단어를 잇지 못해 사용자 승리로 끝낸다.
            Future<?> finishTask = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                Member user1 = memberService.findByUsername("user1").get();
                Game game = gameService.findOwnedByIdForUpdate(gameId, user1, null);

                locked.countDown();
                sleep(300);

                gameService.finish(game, GameResult.WIN, GameEndReason.NO_WORD);
            }));

            // 위 작업이 대전을 잠근 뒤에 대전 시작을 보낸다. (순서를 강제해 타이밍과 관계없이 같은 결과가 나오게 함)
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<Long> startTask = executor.submit(() -> transactionTemplate.execute(status ->
                    gameService.startForMember(memberService.findByUsername("user1").get()).getId()
            ));

            finishTask.get(10, TimeUnit.SECONDS);
            long newGameId = startTask.get(10, TimeUnit.SECONDS);

            Game finished = gameRepository.findById(gameId).get();

            assertThat(finished.getStatus()).isEqualTo(GameStatus.FINISHED);
            assertThat(finished.getResult()).isEqualTo(GameResult.WIN);
            assertThat(finished.getEndReason()).isEqualTo(GameEndReason.NO_WORD);
            assertThat(gameRepository.findById(newGameId).get().getStatus()).isEqualTo(GameStatus.IN_PROGRESS);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
