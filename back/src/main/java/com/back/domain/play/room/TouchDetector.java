package com.back.domain.play.room;

import static com.back.domain.play.room.Geometry.overlaps;
import static com.back.domain.play.room.Geometry.sq;

import com.back.domain.play.game.place.Part;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** 캐릭터와 블록의 닿음 판정. 방의 loop 스레드에서만 쓴다 */
final class TouchDetector {

    /** 이만큼 떨어져 있어도 닿은 것으로 본다. 벽에 막힌 캐릭터는 벽과 겹치지 않기 때문이다 */
    static final double TOUCH_MARGIN = 0.15;
    /** 블록을 한 번에 이보다 멀리 옮기면 순간이동으로 본다. 화면도 이때는 부드럽게 옮기지 않는다. partMotion.ts 의 MAX_SLIDE_DISTANCE 와 같아야 한다 */
    private static final double MAX_PART_STEP = 8;

    interface Listener {
        /** @param side 닿은 블록의 면 */
        void onTouch(PlayerState p, String partId, String side);

        void onTouchEnded(PlayerState p, String partId);
    }

    /** 방의 블록과 플레이어. 판정하는 동안에도 스크립트가 바꿀 수 있다 */
    private final Map<String, Part> parts;
    private final Map<String, PlayerState> players;
    private final boolean is2d;
    private final Listener listener;
    /**
     * 옮겨진 블록 id → (그때의 turn → 옮기기 전 자리). 블록이 어느 쪽에서 다가와 닿았는지 볼 때 쓴다.
     * 한 사람의 핸들러가 옮긴 블록을 뒤의 사람은 같은 틱에 이미 옮겨진 자리로 판정하므로, 사람마다 마지막 판정 뒤의 이동만 골라 본다.
     */
    private final Map<String, TreeMap<Integer, double[]>> movedFrom = new HashMap<>();
    /** 지금까지 한 사람씩 닿음을 판정한 횟수 */
    private int turn;

    TouchDetector(Map<String, Part> parts, Map<String, PlayerState> players, boolean is2d, Listener listener) {
        this.parts = parts;
        this.players = players;
        this.is2d = is2d;
        this.listener = listener;
    }

    /** 새로 들어온 플레이어를 지금부터 판정한다 */
    void join(PlayerState p) {
        p.touchTurn = turn;
    }

    /** 블록을 옮기기 직전에 부른다 */
    void recordMove(Part part) {
        movedFrom.computeIfAbsent(part.id, id -> new TreeMap<>()).putIfAbsent(turn, part.position);
    }

    /** 캐릭터 상자와 블록 상자가 겹치기 시작한 순간에 onTouch, 떨어진 순간에 onTouchEnded 를 부른다 (로블록스 Touched, TouchEnded 와 같음). */
    void detect() {
        int firstTurn = turn;
        for (PlayerState p : new ArrayList<>(players.values())) detect(p);
        // 이번 판정 전에 옮긴 것은 모두가 보았다
        movedFrom.values().removeIf(moves -> {
            moves.headMap(firstTurn, true).clear();
            return moves.isEmpty();
        });
    }

    private void detect(PlayerState p) {
        double[] half = p.half();
        Map<String, Double> touchedAt = findTouched(p, half);
        Map<String, String> sides = findNewSides(p, half, touchedAt.keySet());
        p.touchTurn = ++turn;
        p.path.reset(p.pos); // 아래에서 스크립트가 순간이동시킬 수 있으므로 먼저 비운다

        Set<String> notified = new LinkedHashSet<>(p.touching);
        int seq = p.seq;
        for (String partId : touchedAt.keySet().stream().sorted(Comparator.comparing(touchedAt::get)).toList()) {
            // 앞의 블록이 순간이동시켰으면 그 뒤의 길은 가지 않은 것이다
            if (p.seq != seq || !players.containsKey(p.id)) break;
            if (notified.add(partId)) listener.onTouch(p, partId, sides.get(partId));
        }
        // 이미 알린 블록과 계속 닿아 있으면 다시 알리지 않는다. 밟은 블록 위로 순간이동시켜도 끝없이 되풀이되지 않게, 옮겨 간 자리에서 본다
        List<String> ended = notified.stream().filter(id -> !parts.containsKey(id) || !overlaps(p.pos, half, parts.get(id), TOUCH_MARGIN)).toList();
        ended.forEach(notified::remove);
        p.touching = notified;
        for (String partId : ended) listener.onTouchEnded(p, partId);
    }

    /** 닿은 블록 id → 지난 판정부터 지나온 길에서 처음 닿은 때. 움직이지 않았는데 닿은 블록(블록이 다가온 경우)은 무한대라 맨 뒤가 된다 */
    private Map<String, Double> findTouched(PlayerState p, double[] half) {
        Map<String, Double> touchedAt = new LinkedHashMap<>();
        for (Part part : parts.values()) {
            double at = p.path.firstTouch(part, half, TOUCH_MARGIN);
            if (at < Double.POSITIVE_INFINITY || overlaps(p.pos, half, part, TOUCH_MARGIN)) {
                touchedAt.put(part.id, at);
            }
        }
        return touchedAt;
    }

    /** 새로 닿은 블록 id → 닿은 면 */
    private Map<String, String> findNewSides(PlayerState p, double[] half, Set<String> touched) {
        Map<String, String> sides = new HashMap<>();
        List<Part> solids = touched.stream().map(parts::get).filter(part -> part.canCollide).toList();
        for (String partId : touched) {
            if (p.touching.contains(partId)) continue;
            Part part = parts.get(partId);
            sides.put(partId, p.path.touchedSide(part, partFrom(part, p.touchTurn), half, TOUCH_MARGIN, is2d, solids));
        }
        return sides;
    }

    /** 이 사람을 마지막으로 판정한 때(since) 블록이 있던 자리. 순간이동했으면 다가온 쪽이 없으므로 지금 자리 */
    private double[] partFrom(Part part, int since) {
        TreeMap<Integer, double[]> moves = movedFrom.get(part.id);
        Map.Entry<Integer, double[]> first = moves == null ? null : moves.ceilingEntry(since);
        if (first == null) return part.position;
        double[] from = first.getValue();
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += sq(part.position[i] - from[i]);
        return sum > sq(MAX_PART_STEP) ? part.position : from;
    }
}
