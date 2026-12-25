package com.back.domain.play.room;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/** 스크립트의 after, every. 방의 loop 스레드에서만 쓴다 */
final class Timers {

    private final Map<Integer, Timer> timers = new HashMap<>();

    void set(int id, double delayMs, boolean repeat, long now) {
        long d = (long) Math.max(0, Math.min(delayMs, 3_600_000));
        timers.put(id, new Timer(now + d, repeat ? Math.max(d, Room.TICK_MS) : 0));
    }

    void clear(int id) {
        timers.remove(id);
    }

    /** 때가 된 타이머를 이른 것부터 알린다. onDue 에서 타이머를 더하거나 취소해도 된다 */
    void runDue(long now, IntConsumer onDue) {
        List<Map.Entry<Integer, Timer>> due = new ArrayList<>();
        for (Map.Entry<Integer, Timer> e : timers.entrySet()) if (e.getValue().dueAt <= now) due.add(e);
        due.sort((a, b) -> Long.compare(a.getValue().dueAt, b.getValue().dueAt));
        for (Map.Entry<Integer, Timer> e : due) {
            Timer timer = e.getValue();
            if (timers.get(e.getKey()) != timer) continue; // 앞선 타이머가 취소함
            if (timer.periodMs > 0) {
                timer.dueAt += timer.periodMs;
                if (timer.dueAt <= now) timer.dueAt = now + timer.periodMs; // 밀렸으면 따라잡지 않고 건너뜀
            } else {
                timers.remove(e.getKey());
            }
            onDue.accept(e.getKey());
        }
    }

    private static final class Timer {
        long dueAt;
        final long periodMs;

        Timer(long dueAt, long periodMs) {
            this.dueAt = dueAt;
            this.periodMs = periodMs;
        }
    }
}
