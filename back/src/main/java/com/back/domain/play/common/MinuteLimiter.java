package com.back.domain.play.common;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 게임마다 최근 1분 동안의 호출 수를 제한한다. */
public final class MinuteLimiter {
    private final int max;
    private final Map<Long, Deque<Long>> recentByGame = new ConcurrentHashMap<>();

    public MinuteLimiter(int max) {
        this.max = max;
    }

    /** @return 한도 안이면 true (이번 호출을 센다), 넘었으면 false */
    public boolean tryAcquire(long gameId) {
        Deque<Long> times = recentByGame.computeIfAbsent(gameId, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > 60_000) times.pollFirst();
            if (times.size() >= max) return false;
            times.addLast(now);
            return true;
        }
    }
}
