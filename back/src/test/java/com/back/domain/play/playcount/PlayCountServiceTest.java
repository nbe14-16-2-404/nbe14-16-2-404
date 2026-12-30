package com.back.domain.play.playcount;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppDeleteService;
import com.back.domain.play.game.service.GameAppService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

// 방에 들어올 때 불리는지는 PlaySocketJoinTest에서 본다.
// 여러 스레드가 함께 저장하므로 @Transactional로 되돌리지 않고 직접 지운다.
@SpringBootTest
@ActiveProfiles("test")
class PlayCountServiceTest {
    static final LocalDateTime START = LocalDateTime.of(2026, 1, 1, 12, 0);

    @Autowired
    PlayCountService playCountService;
    @Autowired
    GamePlayRepository gamePlayRepository;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameAppDeleteService gameAppDeleteService;
    @Autowired
    MemberService memberService;

    Member owner;
    long playerId;
    long gameId;

    @BeforeEach
    void setUp() {
        owner = memberService.findByUsername("user1").get();
        playerId = memberService.findByUsername("user2").get().getId();
        gameId = gameAppService.create(owner, "횟수 테스트", "", Place.template("3d")).getId();
    }

    @AfterEach
    void tearDown() {
        gamePlayRepository.deleteAll(gamePlayRepository.findAll().stream().filter(p -> p.getGameAppId() == gameId).toList());
        gameAppDeleteService.delete(owner, gameId);
    }

    PlayCount count() {
        return playCountService.count(List.of(gameId)).get(gameId);
    }

    @Test
    @DisplayName("마지막 입장에서 10분이 지나기 전의 재입장은 세지 않고, 10분이 지나면 센다")
    void reentryWindow() {
        LocalDateTime again = START.plus(PlayCountService.REENTRY_WINDOW).minusSeconds(1);

        playCountService.write(gameId, playerId, START);
        playCountService.write(gameId, playerId, again);
        assertThat(count()).isEqualTo(new PlayCount(gameId, 1, 1));

        // 처음 입장이 아니라 마지막 입장부터 10분을 센다
        playCountService.write(gameId, playerId, START.plus(PlayCountService.REENTRY_WINDOW));
        assertThat(count().plays()).isEqualTo(1);

        playCountService.write(gameId, playerId, START.plus(PlayCountService.REENTRY_WINDOW.multipliedBy(2)));
        assertThat(count()).isEqualTo(new PlayCount(gameId, 2, 1));
    }

    @Test
    @DisplayName("10분 넘게 플레이하다 새로고침하면 세지 않고, 나간 지 10분이 지나면 센다")
    void reentryAfterLongPlay() {
        LocalDateTime leftAt = START.plusMinutes(30);
        playCountService.write(gameId, playerId, START);
        gamePlayRepository.recordLeave(gameId, playerId, leftAt);

        playCountService.write(gameId, playerId, leftAt.plusSeconds(1));
        assertThat(count().plays()).isEqualTo(1);

        // 다른 탭이 먼저 기록한 뒤의 시각을 늦게 온 퇴장이 되돌리지 않는다
        gamePlayRepository.recordLeave(gameId, playerId, START);
        playCountService.write(gameId, playerId, leftAt.plus(PlayCountService.REENTRY_WINDOW));
        assertThat(count().plays()).isEqualTo(1);

        playCountService.write(gameId, playerId, leftAt.plus(PlayCountService.REENTRY_WINDOW.multipliedBy(2)));
        assertThat(count()).isEqualTo(new PlayCount(gameId, 2, 1));
    }

    @Test
    @DisplayName("같은 회원이 동시에 여러 번 들어와도 한 번만 센다. 처음 들어올 때도, 나중에 다시 들어올 때도 같다")
    void concurrentEntries() throws Exception {
        writeAtOnce(START);
        assertThat(count()).isEqualTo(new PlayCount(gameId, 1, 1));

        writeAtOnce(START.plusDays(1));
        assertThat(count()).isEqualTo(new PlayCount(gameId, 2, 1));
    }

    void writeAtOnce(LocalDateTime playedAt) throws Exception {
        int threads = 5;
        CyclicBarrier ready = new CyclicBarrier(threads);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> writes = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                writes.add(pool.submit(() -> {
                    ready.await();
                    playCountService.write(gameId, playerId, playedAt);
                    return null;
                }));
            }
            for (Future<?> write : writes) write.get(); // 예외가 나면 여기서 실패한다
        }
    }
}
