package com.back.domain.play.playcount;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.repository.GameAppRepository;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 발행한 게임이 몇 번, 몇 명에게 플레이됐는지 센다. 게임 주인만 내 게임 목록에서 본다.
 * 같은 기록으로 회원이 최근에 플레이한 게임도 찾는다.
 * <p>
 * 참고용 숫자라 게임을 방해하지 않는 것이 먼저다. 다른 스레드에서 저장하고, 실패하면 로그만 남기고 버린다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PlayCountService {
    /**
     * 방에서 나간 지 이만큼 지나지 않은 재입장(새로고침, 끊겼다 다시 연결)은 새 플레이로 세지 않는다.
     * 신호 없이 끊긴 사람이 서버가 알아채기 전에 돌아오면 나간 때를 아직 몰라 마지막 입장부터 잰다. 드물어서 그대로 둔다.
     */
    static final Duration REENTRY_WINDOW = Duration.ofMinutes(10);
    static final int MAX_RECENT_GAMES = 6;
    /** 서버를 내릴 때 밀린 기록을 기다리는 시간. DB가 느려도 종료가 오래 걸리지 않게 한다 */
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(5);

    private final GameAppRepository gameAppRepository;
    private final GamePlayRepository gamePlayRepository;
    // 운영 DB 연결이 5개뿐이라, 입장이 몰려도 연결을 하나만 쓰게 한 줄로 저장한다
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "play-count");
        t.setDaemon(true);
        return t;
    });

    /** 회원이 발행본 방에 들어왔을 때 부른다. DB를 기다리지 않고, 예외도 던지지 않는다. */
    public void record(long gameAppId, long memberId) {
        LocalDateTime playedAt = LocalDateTime.now();
        execute(gameAppId, () -> write(gameAppId, memberId, playedAt));
    }

    /** 회원이 발행본 방에서 나갔을 때 부른다. {@link #record}와 같이 기다리지 않고, 예외도 던지지 않는다. */
    public void recordLeave(long gameAppId, long memberId) {
        LocalDateTime leftAt = LocalDateTime.now();
        execute(gameAppId, () -> gamePlayRepository.recordLeave(gameAppId, memberId, leftAt));
    }

    private void execute(long gameAppId, Runnable write) {
        try {
            executor.execute(() -> {
                try {
                    write.run();
                } catch (RuntimeException e) {
                    log.warn("게임 {}의 플레이 기록을 저장하지 못해 버립니다.", gameAppId, e);
                }
            });
        } catch (RejectedExecutionException e) {
            log.warn("서버를 내리는 중이라 게임 {}의 플레이 기록을 버립니다.", gameAppId);
        }
    }

    /** 재배포 때는 옛 서버와 새 서버가 잠깐 함께 돌 수 있어, 동시에 불려도 맞게 센다. */
    void write(long gameAppId, long memberId, LocalDateTime playedAt) {
        // 주인이 자기 게임을 확인하러 들어온 것은 세지 않는다
        if (!gameAppRepository.existsByIdAndOwnerIdNot(gameAppId, memberId)) return;
        if (gamePlayRepository.recordAgain(gameAppId, memberId, playedAt, playedAt.minus(REENTRY_WINDOW)) > 0) return;
        try {
            gamePlayRepository.save(new GamePlay(gameAppId, memberId, playedAt));
        } catch (DataIntegrityViolationException e) {
            // 같은 회원의 첫 입장이 방금 다른 곳에서 저장됐다. 이번 것은 바로 이은 재입장이라 더 세지 않는다
        }
    }

    /** @return 게임 번호 → 합계. 아무도 플레이하지 않은 게임은 0번 0명 */
    @Transactional(readOnly = true)
    public Map<Long, PlayCount> count(Collection<Long> gameAppIds) {
        Map<Long, PlayCount> counts = gameAppIds.stream()
                .collect(Collectors.toMap(Function.identity(), id -> new PlayCount(id, 0, 0)));
        gamePlayRepository.countByGameAppIds(gameAppIds).forEach(count -> counts.put(count.gameAppId(), count));
        return counts;
    }

    /** 회원이 최근에 플레이한 공개 게임. 마지막 플레이 시각 순으로 {@value #MAX_RECENT_GAMES}개까지 */
    @Transactional(readOnly = true)
    public List<GameApp> findRecentGames(long memberId) {
        return gamePlayRepository.findRecentPublishedGames(memberId, Limit.of(MAX_RECENT_GAMES));
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        try {
            if (executor.awaitTermination(SHUTDOWN_WAIT.toMillis(), TimeUnit.MILLISECONDS)) return;
            log.warn("서버를 내리면서 끝나지 않은 플레이 기록을 버립니다.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        executor.shutdownNow();
    }
}
