package com.back.domain.play.vocabulary;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 회원이 만든 게임이 사전 API를 부르는 횟수를 아낀다.
 * 플랫폼 키 하나를 끝말잇기 대전과 함께 쓰므로, 게임이 하루 한도를 다 쓰면 대전에서도 단어를 확인할 수 없다.
 */
final class DictionaryBudget {
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    /** 사전에 없던 단어를 기억하는 시간. 사전에 없는 단어는 DB에 남지 않아, 기억하지 않으면 매번 API를 부른다. */
    private static final long UNKNOWN_NANOS = Duration.ofHours(1).toNanos();
    private static final int MAX_UNKNOWN = 5000;

    private final int maxPerDay;
    private LocalDate day;
    private int calls;
    /** 사전에 없던 단어 → 기억한 시각. 너무 많아지면 오래된 것부터 지운다 */
    private final Map<String, Long> unknown = new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_UNKNOWN;
        }
    };

    DictionaryBudget(int maxPerDay) {
        this.maxPerDay = maxPerDay;
    }

    /** @return 오늘 더 불러도 되면 true (이번 호출을 센다) */
    synchronized boolean tryCall() {
        LocalDate today = LocalDate.now(KOREA);
        if (!today.equals(day)) {
            day = today;
            calls = 0;
        }
        if (calls >= maxPerDay) return false;
        calls++;
        return true;
    }

    synchronized boolean isUnknown(String name) {
        Long at = unknown.get(name);
        if (at == null) return false;
        if (System.nanoTime() - at < UNKNOWN_NANOS) return true;
        unknown.remove(name);
        return false;
    }

    synchronized void rememberUnknown(String name) {
        unknown.put(name, System.nanoTime());
    }
}
