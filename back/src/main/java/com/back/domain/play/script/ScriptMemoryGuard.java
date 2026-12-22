package com.back.domain.play.script;

import com.sun.management.ThreadMXBean;
import lombok.extern.slf4j.Slf4j;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.util.Collection;
import java.util.Comparator;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 회원 스크립트가 서버 메모리나 CPU를 다 쓰지 못하게 지켜본다. 넘으면 그 스크립트만 멈춘다.
 *
 * <p>무료판 GraalJS에는 스크립트별 메모리 상한(sandbox.MaxHeapMemory)이 없다. 그래서 두 가지로 나눠 막는다.
 * <ul>
 *   <li>한 번에 많이 쓰기: 이벤트 하나를 처리하는 동안 새로 쓴 메모리가 {@link #CALL_LIMIT_BYTES}를 넘으면 멈춘다.</li>
 *   <li>조금씩 쌓기: 정리(GC)한 뒤에도 서버 힙이 {@link #HEAP_PRESSURE} 넘게 차 있으면, 메모리를 가장 빨리 쓰는 스크립트를 멈춘다.
 *       멈춰도 힙이 비지 않으면 다른 스크립트까지 연달아 멈추지는 않는다.</li>
 * </ul>
 * 실행 시간도 여기서 잰다. 문장 수 제한은 정규식이나 긴 문자열 검색처럼 내장 함수 하나가 오래 도는 것을 세지 못하므로,
 * 이벤트 하나가 CPU를 {@link #CALL_CPU_LIMIT_NANOS}보다 오래 쓰면 멈춘다. (서버가 바빠서 기다린 시간은 세지 않는다)
 * <p>
 * 스크립트가 붙잡고 있는 양을 직접 잴 수는 없어서, 두 번째는 어림이다. 서버가 멈추기 직전에만 쓰는 마지막 수단이다.
 */
@Slf4j
final class ScriptMemoryGuard {
    static final long CALL_LIMIT_BYTES = 64L << 20;
    static final long CALL_CPU_LIMIT_NANOS = 2_000_000_000L;
    static final double HEAP_PRESSURE = 0.85;
    /** 스크립트를 멈춰서 힙의 이만큼도 비지 않았으면, 그 스크립트가 원인이 아니었다고 본다 */
    static final double HEAP_STEP = 0.05;
    /** 지금까지 이보다 적게 쓴 스크립트는 멈춰도 도움이 되지 않으므로 고르지 않는다 */
    private static final long MIN_VICTIM_BYTES = 32L << 20;
    private static final long CHECK_INTERVAL_MS = 20;

    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    /** 오래 살아남은 객체가 모이는 힙 영역. 못 찾으면 null이고, 두 번째 검사는 하지 않는다 */
    private static final MemoryPoolMXBean OLD_GEN = findOldGen();
    private static final Set<Usage> USAGES = ConcurrentHashMap.newKeySet();
    /** 감시 스레드에서만 쓴다 */
    private static final HeapPressure PRESSURE = new HeapPressure();

    static {
        if (OLD_GEN == null) log.warn("오래된 객체 영역을 찾지 못해, 조금씩 쌓는 스크립트는 막지 못합니다. GC 설정을 확인하세요.");
        if (THREADS.isThreadCpuTimeSupported()) THREADS.setThreadCpuTimeEnabled(true);
        else log.warn("CPU 시간을 잴 수 없는 환경이라, 오래 도는 스크립트를 시간으로 멈추지 못합니다.");
        Thread t = new Thread(ScriptMemoryGuard::watch, "script-memory-guard");
        t.setDaemon(true);
        t.start();
    }

    private ScriptMemoryGuard() {
    }

    enum Reason { MEMORY, TIME }

    /** @param stop 스크립트를 멈추는 동작. 별도 스레드에서 불린다 */
    static Usage register(Runnable stop) {
        Usage usage = new Usage(stop);
        USAGES.add(usage);
        return usage;
    }

    /** 스크립트 하나가 쓴 메모리와 CPU. begin/end는 방의 루프 스레드에서만 부른다. */
    static final class Usage {
        private final Runnable stop;
        private final long createdAt = System.nanoTime();
        private long threadId;
        private long startBytes;
        private long startCpu;
        private volatile boolean running;
        private volatile long totalBytes;
        private volatile Reason exceeded;

        Usage(Runnable stop) {
            this.stop = stop;
        }

        void begin() {
            threadId = Thread.currentThread().threadId();
            startBytes = THREADS.getThreadAllocatedBytes(threadId);
            startCpu = THREADS.getThreadCpuTime(threadId);
            running = true; // 위 값들을 쓴 뒤에 켜야 감시 스레드가 옛 값을 보지 않는다
        }

        void end() {
            running = false;
            totalBytes += THREADS.getThreadAllocatedBytes(threadId) - startBytes;
        }

        boolean isMemoryExceeded() {
            return exceeded == Reason.MEMORY;
        }

        boolean isTimeExceeded() {
            return exceeded == Reason.TIME;
        }

        void unregister() {
            USAGES.remove(this);
        }

        /** @return 이벤트 하나의 한도를 넘었으면 그 이유, 아니면 null */
        private Reason overCallLimit() {
            if (!running) return null;
            long bytes = THREADS.getThreadAllocatedBytes(threadId) - startBytes;
            long cpu = THREADS.getThreadCpuTime(threadId) - startCpu;
            if (!running) return null;
            return bytes > CALL_LIMIT_BYTES ? Reason.MEMORY : cpu > CALL_CPU_LIMIT_NANOS ? Reason.TIME : null;
        }

        /** 1분에 쓴 양. 막 열린 방이 시작할 때 쓴 메모리 때문에 뽑히지 않게, 1분이 안 된 것은 1분으로 친다 */
        private double bytesPerMinute() {
            return totalBytes / Math.max(1.0, (System.nanoTime() - createdAt) / 60e9);
        }

        /** 멈추기는 스크립트가 실제로 멈출 때까지 기다리므로, 감시가 함께 막히지 않게 다른 스레드에서 한다. */
        Thread exceed(Reason reason) {
            exceeded = reason;
            unregister();
            Thread t = new Thread(stop, "script-stop");
            t.setDaemon(true);
            t.start();
            return t;
        }
    }

    private static void watch() {
        while (true) {
            try {
                Thread.sleep(CHECK_INTERVAL_MS);
                for (Usage usage : USAGES) {
                    Reason reason = usage.overCallLimit();
                    if (reason != null) usage.exceed(reason);
                }
                checkHeap();
            } catch (Throwable t) { // 감시가 끊기면 안 된다. 메모리 부족 오류가 여기서 날 수도 있다
                log.warn("스크립트 메모리 검사 실패", t);
            }
        }
    }

    /**
     * 정리(GC)한 뒤에도 힙이 차 있을 때 스크립트를 더 멈출지 정한다.
     * 힙이 찬 원인이 스크립트가 아닐 수도 있다. 하나를 멈춰도 힙이 비지 않으면, 힙이 더 차오르기 전에는 다른 스크립트를 멈추지 않는다.
     */
    static final class HeapPressure {
        /** 멈춰도 소용없었을 때의 사용량. 그런 적이 없으면 -1 */
        private long uselessAt = -1;

        boolean shouldStop(long used, long max) {
            if (used <= max * HEAP_PRESSURE) {
                uselessAt = -1;
                return false;
            }
            return uselessAt < 0 || used >= uselessAt + max * HEAP_STEP;
        }

        /** 하나를 멈추고 정리한 뒤에 부른다. */
        void stopped(long before, long after, long max) {
            uselessAt = before - after >= max * HEAP_STEP ? -1 : after;
        }
    }

    private static void checkHeap() throws InterruptedException {
        if (OLD_GEN == null) return;
        var afterGc = OLD_GEN.getCollectionUsage();
        if (afterGc == null || afterGc.getMax() <= 0) return;
        if (!PRESSURE.shouldStop(afterGc.getUsed(), afterGc.getMax())) return;

        Usage usage = heaviest(USAGES);
        if (usage == null) return;
        log.warn("서버 메모리가 부족해 스크립트 하나를 멈춥니다. 지금까지 쓴 메모리 {}MB", usage.totalBytes >> 20);
        usage.exceed(Reason.MEMORY).join(1000); // 다 닫힌 뒤에 재야 한다. 안 닫히는 스크립트 때문에 감시가 막히지 않게 1초까지만 기다린다
        // 바로 정리해 다시 재야, 멈춘 효과가 있었는지 알 수 있다.
        // 1초 안에 안 닫혔어도 그대로 잰다. 판단을 건너뛰면 그 스크립트가 닫히기를 기다리지 않고 20ms마다 정상 스크립트를 하나씩 멈추게 된다.
        System.gc();
        PRESSURE.stopped(afterGc.getUsed(), OLD_GEN.getCollectionUsage().getUsed(), afterGc.getMax());
    }

    /** 메모리를 가장 빨리 쓰는 스크립트. 멈출 만한 것이 없으면 null */
    static Usage heaviest(Collection<Usage> usages) {
        return usages.stream()
                .filter(usage -> usage.totalBytes > MIN_VICTIM_BYTES)
                .max(Comparator.comparingDouble(Usage::bytesPerMinute))
                .orElse(null);
    }

    private static MemoryPoolMXBean findOldGen() {
        return ManagementFactory.getMemoryPoolMXBeans().stream()
                .filter(pool -> pool.getType() == MemoryType.HEAP && pool.isCollectionUsageThresholdSupported())
                .filter(pool -> pool.getName().contains("Old") || pool.getName().contains("Tenured"))
                .findFirst().orElse(null);
    }
}
