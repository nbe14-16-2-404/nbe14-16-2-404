package com.back.domain.play.report;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.entity.GameVersion;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.repository.GameVersionRepository;
import com.back.domain.play.game.service.GameAppService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

// 여러 스레드가 함께 저장하므로 @Transactional로 되돌리지 않고 직접 지운다.
@SpringBootTest
@ActiveProfiles("test")
class GameReportConcurrencyTest {
    @Autowired
    GameReportService gameReportService;
    @Autowired
    GameReportRepository gameReportRepository;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameAppRepository gameAppRepository;
    @Autowired
    GameVersionRepository gameVersionRepository;
    @Autowired
    MemberService memberService;

    Member reporter;
    long gameId;

    @BeforeEach
    void setUp() {
        Member owner = memberService.findByUsername("user1").get();
        reporter = memberService.findByUsername("user2").get();
        gameId = gameAppService.create(owner, "동시 신고 테스트", "", Place.template("3d")).getId();
        gameAppService.publish(owner, gameId);
    }

    @AfterEach
    void tearDown() {
        gameReportRepository.deleteAll(reports());
        for (int version : new int[]{GameVersion.DRAFT, 1})
            gameVersionRepository.delete(gameVersionRepository.findByGameAppIdAndVersion(gameId, version).get());
        gameAppRepository.deleteById(gameId);
    }

    List<GameReport> reports() {
        return gameReportRepository.findAll().stream().filter(report -> report.getGameAppId() == gameId).toList();
    }

    @Test
    @DisplayName("같은 회원이 동시에 여러 번 신고해도 오류 없이 한 줄만 남는다")
    void sameMember() throws Exception {
        List<Runnable> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++)
            tasks.add(() -> gameReportService.report(reporter, gameId, GameReportReason.SPAM, ""));

        for (Future<?> result : runAtOnce(tasks)) result.get(); // 예외가 나면 여기서 실패한다

        assertThat(reports()).hasSize(1);
    }

    @Test
    @DisplayName("비공개 처리와 동시에 들어온 신고는 함께 처리되거나 404가 되고, 처리되지 않은 채 남지 않는다")
    void withHide() throws Exception {
        List<Future<?>> results = runAtOnce(List.of(
                () -> gameAppService.hide(gameId),
                () -> gameReportService.report(reporter, gameId, GameReportReason.SPAM, "")));

        results.get(0).get();
        try {
            results.get(1).get();
        } catch (ExecutionException e) {
            assertThat(e.getCause()).isInstanceOf(NoSuchElementException.class);
        }
        assertThat(reports()).allMatch(report -> report.getResolvedAt() != null);
    }

    List<Future<?>> runAtOnce(List<Runnable> tasks) {
        CyclicBarrier ready = new CyclicBarrier(tasks.size());
        List<Future<?>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(tasks.size())) {
            for (Runnable task : tasks)
                results.add(pool.submit(() -> {
                    ready.await();
                    task.run();
                    return null;
                }));
        }
        return results;
    }
}
