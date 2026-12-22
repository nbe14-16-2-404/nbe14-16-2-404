package com.back.domain.play.room;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MoveBudgetTest {
    static final double SPEED = 90;
    static final double SLACK = 3;

    MoveBudget move;

    @BeforeEach
    void setUp() {
        move = new MoveBudget(SPEED, SLACK);
        move.reset(0);
    }

    @Test
    @DisplayName("보통 속도로 50ms마다 위치를 보내면 계속 받아들인다")
    void t1() {
        for (int i = 1; i <= 100; i++) {
            assertThat(move.tryMove(0.8, i * 50L)).isTrue(); // 걷기 속도 16/초 = 50ms에 0.8칸
        }
    }

    @Test
    @DisplayName("위치를 1ms마다 보내도, 1초 동안 갈 수 있는 거리(속도 + 여유)보다 멀리 가지 못한다")
    void t2() {
        double moved = 0;
        int rejected = 0;
        for (int i = 1; i <= 1000; i++) {
            if (move.tryMove(4.4, i)) moved += 4.4; // 고치기 전에는 메시지마다 4.4칸이 통과했다
            else rejected++;
        }

        assertThat(moved).isLessThanOrEqualTo(SPEED + SLACK);
        assertThat(rejected).isPositive();
    }

    @Test
    @DisplayName("오래 멈춰 있다가도 1초 분량 + 여유보다 멀리 한 번에 가지 못한다")
    void t3() {
        assertThat(move.tryMove(SPEED + SLACK + 1, 10_000)).isFalse();
        assertThat(move.tryMove(SPEED + SLACK, 10_001)).isTrue();
    }

    @Test
    @DisplayName("너무 먼 이동은 거리를 쓰지 않으므로, 이어서 온 정상 이동은 받아들인다")
    void t4() {
        assertThat(move.tryMove(50, 100)).isFalse(); // 0.1초 동안 갈 수 있는 거리는 9 + 여유 3
        assertThat(move.tryMove(5, 150)).isTrue();
    }

    @Test
    @DisplayName("다시 시작하면(입장·텔레포트) 여유 거리만 남는다")
    void t5() {
        move.tryMove(0, 1000); // 1초 동안 쌓임
        move.reset(1000);

        assertThat(move.tryMove(SLACK + 0.1, 1000)).isFalse();
        assertThat(move.tryMove(SLACK, 1000)).isTrue();
    }
}
