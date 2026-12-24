package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;

import java.util.ArrayList;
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
