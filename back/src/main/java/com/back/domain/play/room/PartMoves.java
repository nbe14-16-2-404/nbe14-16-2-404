package com.back.domain.play.room;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** moveTo 로 움직이고 있는 블록들. 방의 loop 스레드에서만 쓴다 */
final class PartMoves {

    /** 블록 id → 그 이동 */
    private final Map<String, Move> moves = new LinkedHashMap<>();

    void start(String partId, double[] from, double[] to, double seconds, long now) {
        moves.put(partId, new Move(from, to, now, seconds * 1000));
    }

    void stop(String partId) {
        moves.remove(partId);
    }

    /**
     * 움직이는 블록이 지금 있어야 할 자리를 place 에 알린다. 틱마다 조금씩 더하지 않고 흐른 시간으로 계산하므로, 틱이 밀려도 늦게 도착하지 않는다.
     * 방이 비어 틱이 쉬는 동안에도 타이머처럼 시간은 흐른 것으로 본다.
     *
     * @return 도착해서 이동이 끝난 블록 id
     */
    List<String> advance(long now, BiConsumer<String, double[]> place) {
        List<String> arrived = new ArrayList<>();
        for (Iterator<Map.Entry<String, Move>> it = moves.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Move> entry = it.next();
            place.accept(entry.getKey(), entry.getValue().positionAt(now));
            if (entry.getValue().isDone(now)) {
                it.remove();
                arrived.add(entry.getKey());
            }
        }
        return arrived;
    }

    /** moveTo 한 번. 같은 빠르기로 곧게 간다 */
    private record Move(double[] from, double[] to, long startedAt, double durationMs) {
        boolean isDone(long t) {
            return t - startedAt >= durationMs;
        }

        double[] positionAt(long t) {
            if (isDone(t)) return to.clone(); // 계산 오차 없이 정확히 그 자리에 놓는다
            double ratio = (t - startedAt) / durationMs;
            double[] at = new double[3];
            for (int i = 0; i < 3; i++) at[i] = from[i] + (to[i] - from[i]) * ratio;
            return at;
        }
    }
}
