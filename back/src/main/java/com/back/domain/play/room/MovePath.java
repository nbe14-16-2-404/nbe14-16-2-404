package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 플레이어가 지난 틱부터 지나온 길. 빠르게 지나간 블록도 닿은 것으로 보려고 쓴다.
 * <p>
 * 틱마다 그 순간의 위치만 보면, 한 틱에 2.5씩 움직이는 빠른 캐릭터가 얇은 블록을 그냥 지나칠 수 있다.
 * 처음과 끝만 곧게 이으면 뛰어넘은 블록에도 닿은 것이 되므로, 받은 위치를 순서대로 모두 잇는다.
 * <p>
 * 방 루프 스레드에서만 쓰므로 동기화하지 않는다.
 */
final class MovePath {
    /** 화면은 한 틱에 한두 번 보낸다. 위치를 아주 자주 보내도 판정이 느려지지 않게 이만큼만 기억한다 */
    private static final int MAX_POINTS = 20;

    /**
     * 면에서 이만큼까지는 겹친 것이 아니라 붙어 있는 것으로 본다. 화면은 부딪힌 캐릭터를 면에서 0.0001 떨어뜨려 세우고,
     * 위치를 소수 셋째 자리로 반올림해 보내므로 살짝 파고든 것처럼 올 수 있다
     */
    private static final double FLUSH = 0.01;
    /** 축(x, y, z)마다 블록의 작은 쪽 면과 큰 쪽 면의 이름. 스크립트의 onTouched 가 받는 값이다 */
    private static final String[][] SIDES = {{"left", "right"}, {"bottom", "top"}, {"back", "front"}};
    /** 면을 고를 때 견주는 순서. 똑같으면 앞의 것을 고르므로, 평평한 바닥의 모서리에서는 윗면이 된다 */
    private static final int[] AXES_3D = {1, 0, 2};
    private static final int[] AXES_2D = {1, 0};

    private final List<double[]> points = new ArrayList<>();

    /** 여기서부터 다시 시작한다. 순간이동한 구간은 지나온 길이 아니다 */
    void reset(double[] pos) {
        points.clear();
        points.add(pos);
    }

    void add(double[] pos) {
        if (points.size() == MAX_POINTS) points.removeLast();
        points.add(pos);
    }

    /** 캐릭터의 크기가 바뀌어 중심의 높이가 옮겨졌을 때, 지나온 길도 새 중심으로 고친다. 위치 배열은 방과 함께 쓰므로 새로 만든다 */
    void shiftY(double dy) {
        points.replaceAll(p -> new double[] {p[0], p[1] + dy, p[2]});
    }

    /** half 크기의 상자가 이 길을 따라 움직일 때 블록과 처음 겹친 때. 클수록 나중이고, 겹친 적이 없으면 무한대 */
    double firstTouch(Part part, double[] half, double margin) {
        for (int i = 1; i < points.size(); i++) {
            double enter = enter(points.get(i - 1), points.get(i), part, half, margin);
            if (enter <= 1) return i + enter;
        }
        return Double.POSITIVE_INFINITY;
    }

    /**
     * 캐릭터가 처음 닿은 블록의 면. 블록도 움직였으면 블록에서 본 캐릭터의 움직임으로 정한다.
     *
     * @param partFrom 지난 틱에 블록이 있던 자리. 움직이지 않았거나 순간이동했으면 지금 자리
     * @param solids   함께 닿은 부딪히는 블록. 이어 붙인 블록이면 이음새의 옆면이 아니라 이어진 면으로 정한다
     */
    String touchedSide(Part part, double[] partFrom, double[] half, double margin, boolean flat, Collection<Part> solids) {
        int[] axes = flat ? AXES_2D : AXES_3D;
        String side = sweepSide(part, partFrom, half, margin, axes, solids);
        // 닿음은 블록의 지금 자리로만 판정하므로, 블록의 움직임까지 넣으면 스치지도 않는 때가 있다
        if (side == null) side = sweepSide(part, part.position, half, margin, axes, solids);
        return side != null ? side : shallowestSide(points.getLast(), part, half, axes);
    }

    private String sweepSide(Part part, double[] partFrom, double[] half, double margin, int[] axes, Collection<Part> solids) {
        // 정말 겹치거나 부딪힌 구간이 있으면 그 구간으로 정한다. 여유에만 들어온 구간에서는 어느 면에 닿을지 아직 모른다
        String side = firstEnteredSide(part, partFrom, half, FLUSH, axes, solids);
        return side != null ? side : firstEnteredSide(part, partFrom, half, margin, axes, solids);
    }

    private String firstEnteredSide(Part part, double[] partFrom, double[] half, double margin, int[] axes, Collection<Part> solids) {
        int segments = Math.max(1, points.size() - 1); // 가만히 있었으면 제자리에 머문 구간 하나로 본다
        double[] from = seenFromPart(points.getFirst(), part, partFrom, 0);
        for (int i = 1; i <= segments; i++) {
            double[] to = seenFromPart(points.get(Math.min(i, points.size() - 1)), part, partFrom, (double) i / segments);
            if (enter(from, to, part, half, margin) <= 1) return enteredSide(from, to, part, half, axes, solids);
            from = to;
        }
        return null;
    }

    /** 블록이 partFrom 에서 지금 자리까지 progress(0~1)만큼 왔을 때의 캐릭터 자리를, 블록이 지금 자리에 멈춰 있는 것으로 바꾼 값 */
    private static double[] seenFromPart(double[] pos, Part part, double[] partFrom, double progress) {
        double[] seen = new double[3];
        for (int i = 0; i < 3; i++) seen[i] = pos[i] + (part.position[i] - partFrom[i]) * (1 - progress);
        return seen;
    }

    /**
     * from 에서 to 로 가다가 닿은 면. 축마다 언제부터 겹치는지 보고, 가장 나중에 겹치는 축의 면을 고른다.
     * 닿음의 여유(margin)를 넣으면 바닥에 선 캐릭터가 옆 바닥과 위아래로 이미 겹친 것이 되어 옆면이 나오므로, 여기서는 여유 없이 잰다.
     * 그래서 이 구간 안에서 아직 겹치지 않은 축은 같은 빠르기로 더 간다고 본다. 면에 붙어 있는 축은 끝까지 겹치지 않는다.
     * 다만 이어 붙인 블록의 이음새에서는 더 가지 못하고 옆 블록에 먼저 막히므로, 막히는 그 면을 고른다.
     */
    private static String enteredSide(double[] from, double[] to, Part part, double[] half, int[] axes, Collection<Part> solids) {
        int best = -1;
        double bestAt = 0;
        double bestGap = 0;
        double[] entersAt = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        for (int axis : axes) {
            double fromGap = gap(from, part, half, axis);
            if (fromGap < -FLUSH) continue; // 처음부터 겹쳐 있던 축으로 들어온 것은 아니다
            double toGap = gap(to, part, half, axis);
            double move = to[axis] - from[axis];
            boolean closing = move * (from[axis] - part.position[axis]) < 0;
            boolean stopped = Math.abs(toGap) <= FLUSH; // 면에 막혀 멈췄다
            double at = closing && !stopped ? (fromGap + FLUSH) / Math.abs(move) : Double.POSITIVE_INFINITY;
            entersAt[axis] = closing && stopped ? 1 : at;
            // 둘 다 겹치지 않으면 더 가까운 면. 처음부터 붙어 있던 면이 먼저라, 벽을 타고 내려오다 블록의 윗면 높이에서 멈춰도 옆면이다
            double gap = fromGap <= FLUSH ? 0 : FLUSH + Math.max(0, Math.min(fromGap, toGap));
            if (best < 0 || at > bestAt || (at == bestAt && gap < bestGap)) {
                best = axis;
                bestAt = at;
                bestGap = gap;
            }
        }
        for (int axis : axes) {
            if (entersAt[axis] < bestAt && isStoppedByNeighbor(from, to, entersAt[axis], axis, part, half, solids)) best = axis;
        }
        // 처음부터 파묻혀 있었다. 블록이 그 자리에 생겼거나, 블록이나 캐릭터가 순간이동한 경우다
        return best < 0 ? shallowestSide(from, part, half, axes) : side(from, part, best);
    }

    /** 이 축의 면에 닿는 순간, 같은 높이로 이어 붙인 다른 블록의 면에 막히는지 */
    private static boolean isStoppedByNeighbor(double[] from, double[] to, double at, int axis, Part part, double[] half, Collection<Part> solids) {
        double[] pos = new double[3];
        for (int i = 0; i < 3; i++) pos[i] = from[i] + (to[i] - from[i]) * at;
        double sign = from[axis] < part.position[axis] ? -1 : 1;
        double face = part.position[axis] + sign * part.size[axis] / 2;
        for (Part other : solids) {
            if (other == part || Math.abs(other.position[axis] + sign * other.size[axis] / 2 - face) > FLUSH) continue;
            boolean inFront = true;
            for (int i = 0; i < 3; i++) if (i != axis && gap(pos, other, half, i) >= 0) inFront = false;
            if (inFront) return true;
        }
        return false;
    }

    /** 가장 얕게 겹친 축의 면 */
    private static String shallowestSide(double[] pos, Part part, double[] half, int[] axes) {
        int best = axes[0];
        for (int axis : axes) if (gap(pos, part, half, axis) > gap(pos, part, half, best)) best = axis;
        return side(pos, part, best);
    }

    private static String side(double[] pos, Part part, int axis) {
        return SIDES[axis][pos[axis] < part.position[axis] ? 0 : 1];
    }

    /** 한 축에서 캐릭터와 블록 사이의 거리. 겹쳤으면 음수 */
    private static double gap(double[] pos, Part part, double[] half, int axis) {
        return Math.abs(pos[axis] - part.position[axis]) - half[axis] - part.size[axis] / 2;
    }

    /** from 에서 to 로 곧게 갈 때 세 축이 모두 겹치기 시작하는 때. 0(출발)~1(도착) 중 겹치는 구간을 축마다 좁혀 간다. 없으면 무한대 */
    private static double enter(double[] from, double[] to, Part part, double[] half, double margin) {
        double enter = 0;
        double exit = 1;
        for (int i = 0; i < 3; i++) {
            double reach = half[i] + part.size[i] / 2 + margin;
            double start = from[i] - part.position[i];
            double move = to[i] - from[i];
            if (move == 0) {
                if (Math.abs(start) >= reach) return Double.POSITIVE_INFINITY;
                continue;
            }
            double a = (-reach - start) / move;
            double b = (reach - start) / move;
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
            if (enter >= exit) return Double.POSITIVE_INFINITY;
        }
        return enter;
    }
}
