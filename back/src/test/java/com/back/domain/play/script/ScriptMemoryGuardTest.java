package com.back.domain.play.script;

import com.back.domain.play.script.ScriptMemoryGuard.HeapPressure;
import com.back.domain.play.script.ScriptMemoryGuard.Usage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ScriptMemoryGuardTest {
    static final long MAX = 1000;

    @Test
    @DisplayName("힙이 85%를 넘어야 스크립트를 멈춘다")
    void t1() {
        assertThat(new HeapPressure().shouldStop(850, MAX)).isFalse();
        assertThat(new HeapPressure().shouldStop(851, MAX)).isTrue();
    }

    @Test
    @DisplayName("하나를 멈춰도 힙이 비지 않으면, 더 차오르기 전에는 다른 스크립트를 멈추지 않는다")
    void t2() {
        HeapPressure pressure = new HeapPressure();
        pressure.stopped(900, 899, MAX);

        assertThat(pressure.shouldStop(899, MAX)).isFalse();
        assertThat(pressure.shouldStop(940, MAX)).isFalse();
        assertThat(pressure.shouldStop(949, MAX)).isTrue(); // 그 뒤로 5%가 더 찼다
    }

    @Test
    @DisplayName("멈춘 효과가 있었는데도 아직 차 있으면 다음 스크립트를 멈춘다")
    void t3() {
        HeapPressure pressure = new HeapPressure();
        pressure.stopped(990, 900, MAX);

        assertThat(pressure.shouldStop(900, MAX)).isTrue();
    }

    @Test
    @DisplayName("힙이 한 번 비었다가 다시 차면 처음부터 다시 판단한다")
    void t4() {
        HeapPressure pressure = new HeapPressure();
        pressure.stopped(900, 899, MAX);

        assertThat(pressure.shouldStop(500, MAX)).isFalse();
        assertThat(pressure.shouldStop(860, MAX)).isTrue();
    }

    @Test
    @DisplayName("멈출 스크립트: 메모리를 가장 많이 쓴 것을 고르고, 32MB보다 적게 쓴 것은 고르지 않는다")
    void t5() {
        Usage small = used(1);
        Usage middle = used(40);
        Usage big = used(60);

        assertThat(ScriptMemoryGuard.heaviest(List.of(small, middle, big))).isSameAs(big);
        assertThat(ScriptMemoryGuard.heaviest(List.of(small))).isNull();
        assertThat(ScriptMemoryGuard.heaviest(List.of())).isNull();
    }

    /** 이벤트 하나에서 약 mb만큼 메모리를 새로 쓴 스크립트. 감시 대상에는 등록하지 않는다 */
    static Usage used(int mb) {
        Usage usage = new Usage(() -> {
        });
        usage.begin();
        for (int i = 0; i < mb; i++) sink = new byte[1 << 20];
        usage.end();
        return usage;
    }

    static volatile byte[] sink;
}
