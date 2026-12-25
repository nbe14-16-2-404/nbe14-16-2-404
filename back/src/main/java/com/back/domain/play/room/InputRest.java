package com.back.domain.play.room;

/**
 * 클릭·키 스크립트가 돈 시간만큼 방 전체가 입력을 쉬게 한다. 여러 명이 번갈아 눌러도 틱과 이동이 멈추지 않게 하려는 것이다.
 * 클릭과 키를 번갈아 보내 두 배로 돌리지 못하게 둘이 함께 쓴다. 빠른 스크립트는 거의 쉬지 않는다.
 * <p>
 * 방 루프 스레드에서만 쓰므로 동기화하지 않는다.
 */
final class InputRest {
    /** 쉴 시간이 이만큼 쌓일 때까지는 바로 이어서 받는다. 네트워크 때문에 두 입력이 한꺼번에 도착해도 뒤의 것을 버리지 않는다 */
    static final int SLACK_MS = 50;

    private long until = Long.MIN_VALUE;

    boolean isResting(long nowMs) {
        return nowMs + SLACK_MS < until;
    }

    /** 스크립트가 start 부터 end 까지 돌았다 */
    void add(long startMs, long endMs) {
        until = Math.max(until, startMs) + 2 * (endMs - startMs);
    }
}
