package com.back.domain.play.scripterror;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.script.ServerScript;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 공개 방에서 난 스크립트 오류를 모아 게임 주인에게 보여 준다. 테스트 플레이 방의 오류는 플레이 화면에 바로 보이므로 저장하지 않는다.
 * <p>
 * 오류는 초당 수십 번도 날 수 있고 방 루프에서 불린다. 그래서 {@link #record}는 메모리에서 세기만 하고, 몇 초에 한 번 모아서 저장한다.
 * 참고용 기록이라, 저장에 실패하거나 서버가 갑자기 죽으면 마지막 몇 초는 버린다.
 */
@Service
@Slf4j
public class ScriptErrorService {
    /** 게임마다 남기는 오류 종류 수. 넘으면 오래전에 난 것부터 지운다 */
    static final int MAX_PER_GAME = 20;
    /** 같은 코드 위치에서 남기는 오류 종류 수. 점수처럼 매번 바뀌는 값이 든 오류가 다른 오류를 목록에서 밀어내지 않게 한다 */
    static final int MAX_PER_LOCATION = 3;
    /** 오류 글 끝에 붙는 코드 위치. 예: (server.js:3) */
    private static final Pattern LOCATION = Pattern.compile("\\([^()\\s]+\\.js:\\d+\\)$");

    private record Kind(int version, String message) {
        /** 스크립트가 완전히 멈췄다는 오류. 가장 중요하고 몇 가지뿐이라, 묶거나 버리지 않고 항상 따로 남긴다 */
        boolean isStop() {
            return ServerScript.STOP_REASONS.contains(message);
        }

        boolean isSameLocation(Kind other) {
            return version == other.version && location(message).equals(location(other.message));
        }
    }

    private record Seen(long count, LocalDateTime lastAt) {
    }

    private final GameAppRepository gameAppRepository;
    private final ScriptErrorRepository repository;
    private final TransactionTemplate tx;
    private final long flushMillis;
    /** 저장과 비우기가 겹치지 않게 한다. 겹치면 방금 비운 오류가 다시 저장될 수 있다. 방 루프는 이 락을 기다리지 않는다 */
    private final Object writeLock = new Object();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "script-error-flush");
        t.setDaemon(true);
        return t;
    });

    /** 게임 번호 → 아직 저장하지 않은 오류. 이 객체의 락 안에서만 읽고 쓴다 */
    private Map<Long, Map<Kind, Seen>> pending = new HashMap<>();
    private Clock clock = Clock.systemDefaultZone();
    /** 마지막으로 기록한 시각. 이 객체의 락 안에서만 읽고 쓴다 */
    private LocalDateTime lastTime = LocalDateTime.MIN;

    public ScriptErrorService(GameAppRepository gameAppRepository, ScriptErrorRepository repository,
                              PlatformTransactionManager transactionManager,
                              @Value("${custom.play.scriptErrorFlushMillis:5000}") long flushMillis) {
        this.gameAppRepository = gameAppRepository;
        this.repository = repository;
        this.tx = new TransactionTemplate(transactionManager);
        this.flushMillis = flushMillis;
    }

    /** 방 루프에서 불린다. DB를 기다리지 않는다. */
    public synchronized void record(long gameAppId, int version, String message) {
        if (pending.isEmpty()) executor.schedule(this::flush, flushMillis, TimeUnit.MILLISECONDS);

        Map<Kind, Seen> errors = pending.computeIfAbsent(gameAppId, id -> new LinkedHashMap<>());
        Kind kind = merge(new Kind(version, clean(message)), errors.keySet());
        Seen seen = errors.get(kind);
        // 내용이 매번 다른 오류가 쏟아져도 메모리에 끝없이 쌓이지 않게 한다
        if (seen == null && errors.size() >= MAX_PER_GAME && !kind.isStop()) return;
        errors.put(kind, new Seen(seen == null ? 1 : seen.count() + 1, nextTime()));
    }

    /**
     * 지금 시각. 시계가 촘촘하지 않아 앞의 기록과 같거나 이르면, 그보다 조금 늦은 시각을 준다.
     * 난 순서를 시각으로만 알 수 있어서, 같으면 나중에 난 오류가 뒤로 밀리거나 지워질 수 있다.
     */
    private LocalDateTime nextTime() {
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); // DB는 마이크로초까지만 저장한다
        lastTime = now.isAfter(lastTime) ? now : lastTime.plus(1, ChronoUnit.MICROS);
        return lastTime;
    }

    @Transactional(readOnly = true)
    public List<ScriptErrorDto> findAll(Member actor, long gameAppId) {
        gameAppRepository.findById(gameAppId).get().checkOwner(actor);
        return repository.findByGameAppIdOrderByLastAtDescIdDesc(gameAppId).stream().map(ScriptErrorDto::new).toList();
    }

    /** 고친 뒤 새로 나는 오류만 보려고 비운다. */
    public void clear(Member actor, long gameAppId) {
        synchronized (writeLock) { // 커밋까지 마친 뒤에 풀어야 해서 @Transactional 을 쓰지 않는다
            tx.executeWithoutResult(status -> {
                gameAppRepository.findById(gameAppId).get().checkOwner(actor);
                synchronized (this) {
                    pending.remove(gameAppId);
                }
                repository.deleteAllByGameAppId(gameAppId);
            });
        }
    }

    void flush() {
        synchronized (writeLock) {
            flushPending();
        }
    }

    private void flushPending() {
        Map<Long, Map<Kind, Seen>> batch;
        synchronized (this) {
            batch = pending;
            pending = new HashMap<>();
        }
        batch.forEach((gameAppId, errors) -> {
            try {
                tx.executeWithoutResult(status -> write(gameAppId, errors));
            } catch (RuntimeException e) {
                log.warn("게임 {}의 스크립트 오류 기록을 저장하지 못해 버립니다.", gameAppId, e);
            }
        });
    }

    private void write(long gameAppId, Map<Kind, Seen> errors) {
        Map<Kind, ScriptError> saved = new LinkedHashMap<>();
        for (ScriptError error : repository.findByGameAppIdOrderByLastAtDescIdDesc(gameAppId))
            saved.put(new Kind(error.getGameVersion(), error.getMessage()), error);

        errors.forEach((kind, seen) -> saved
                .computeIfAbsent(merge(kind, saved.keySet()), k -> new ScriptError(gameAppId, k.version(), k.message()))
                .addOccurrences(seen.count(), seen.lastAt()));

        List<ScriptError> latestFirst = new ArrayList<>(saved.values());
        latestFirst.sort((a, b) -> b.getLastAt().compareTo(a.getLastAt()));
        int kept = Math.min(MAX_PER_GAME, latestFirst.size());
        repository.saveAll(latestFirst.subList(0, kept));
        repository.deleteAll(latestFirst.subList(kept, latestFirst.size()).stream().filter(e -> e.getId() != 0).toList());
    }

    /** 처음 보는 종류인데 같은 위치의 종류가 이미 다 찼으면, 그중 하나에 횟수를 더하게 한다. */
    private static Kind merge(Kind kind, Set<Kind> known) {
        if (kind.isStop() || known.contains(kind)) return kind;
        List<Kind> sameLocation = known.stream().filter(k -> !k.isStop() && kind.isSameLocation(k)).toList();
        return sameLocation.size() < MAX_PER_LOCATION ? kind : sameLocation.getFirst();
    }

    /** @return 오류 글 끝의 코드 위치. 없으면 빈 문자열 */
    private static String location(String message) {
        // 긴 글을 처음부터 훑지 않게 끝부분만 본다
        Matcher m = LOCATION.matcher(message.substring(Math.max(0, message.length() - 100)));
        return m.find() ? m.group() : "";
    }

    /**
     * 저장할 수 있는 글로 바꾼다. 스크립트가 throw 로 아무 글이나 넣을 수 있다.
     * 글자를 바꾸기 전에 먼저 줄인다. 아주 긴 글을 모두 훑으면 방이 그동안 멈춘다.
     */
    private static String clean(String message) {
        String text = message;
        if (text.length() > ScriptError.MAX_MESSAGE_CHARS) {
            String tail = "… " + location(text);
            text = text.substring(0, ScriptError.MAX_MESSAGE_CHARS - tail.length()) + tail;
        }
        // PostgreSQL 은 널 문자와 짝이 없는 서로게이트를 저장하지 못한다
        return text.replaceAll("[\\x00\\p{Cs}]", "?");
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
        flush();
    }
}
