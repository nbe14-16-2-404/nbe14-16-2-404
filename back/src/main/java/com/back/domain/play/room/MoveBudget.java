package com.back.domain.play.room;

/**
 * 플레이어가 한 번에 움직일 수 있는 거리를 관리한다. (서버 쪽 스피드핵 방지)
 * <p>
 * 캐릭터는 브라우저가 움직이고 위치만 보내므로, 서버는 "그 시간 동안 그만큼 갈 수 있었는지"만 확인한다.
 * 위치 메시지마다 간격을 따로 재면, 메시지를 아주 자주 보낼 때 메시지마다 여유가 붙어 실제보다 빨리 갈 수 있다.
 * 그래서 시간이 흐른 만큼 "갈 수 있는 거리"를 쌓아 두고, 움직인 거리만큼 꺼내 쓴다.
 * 메시지를 몇 번에 나눠 보내든 실제 시간 동안 갈 수 있는 거리보다 멀리 가지 못한다.
 * <p>
 * 방 루프 스레드에서만 쓰므로 동기화하지 않는다.
 */
final class MoveBudget {
    /** 오래 멈춰 있다가 한 번에 멀리 순간이동하지 못하게, 쌓아 둘 수 있는 거리는 1초 분량 + 여유까지만 */
    private static final double MAX_SAVED_SECONDS = 1;

    private final double speedPerSecond;
    private final double slack;
    private final double max;

    private double budget;
    private long lastAt;

    MoveBudget(double speedPerSecond, double slack) {
        this.speedPerSecond = speedPerSecond;
        this.slack = slack;
        this.max = speedPerSecond * MAX_SAVED_SECONDS + slack;
    }

    /** 입장하거나 서버가 위치를 정했을 때(텔레포트) 다시 시작한다. */
    void reset(long nowMs) {
        budget = slack;
        lastAt = nowMs;
    }

    /** @return 갈 수 있는 거리면 그만큼 쓰고 true. 너무 멀면 쓰지 않고 false */
    boolean tryMove(double distance, long nowMs) {
        long elapsedMs = Math.max(0, nowMs - lastAt);
        lastAt = nowMs;
        budget = Math.min(max, budget + speedPerSecond * elapsedMs / 1000.0);
        if (distance > budget) return false;
        budget -= distance;
        return true;
    }
}
