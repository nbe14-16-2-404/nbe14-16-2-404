package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 닿은 면(onTouched 의 side) 계산. 캐릭터는 가로 2, 키 4, 깊이 2 이고, 부딪혀 멈추면 면에서 0.0001 떨어진다 */
class MovePathTest {
    static final double STOP = 0.0001;

    /** 원점에 놓인 2×2×2 블록. 면은 모두 1 에 있다 */
    final Part box = part(0, 0, 0, 2, 2, 2);

    @Test
    @DisplayName("부딪혀 멈춘 면: 여섯 방향에서 다가와 블록에 막히면 그쪽 면이다")
    void stopped() {
        assertThat(side(box, at(0.5, 5, 0), at(0.2, 3 + STOP, 0))).isEqualTo("top");
        assertThat(side(box, at(0.5, -5, 0), at(0.2, -3 - STOP, 0))).isEqualTo("bottom");
        assertThat(side(box, at(-3, 0.5, 0), at(-2 - STOP, 0, 0))).isEqualTo("left");
        assertThat(side(box, at(3, 0.5, 0), at(2 + STOP, 0, 0))).isEqualTo("right");
        assertThat(side(box, at(0, 0.5, 3), at(0, 0, 2 + STOP))).isEqualTo("front");
        assertThat(side(box, at(0, 0.5, -3), at(0, 0, -2 - STOP))).isEqualTo("back");
    }

    @Test
    @DisplayName("통과하는 블록: 한 틱에 깊이 들어가거나 지나쳐도 들어온 면이다. 비스듬하면 나중에 겹친 축이다")
    void passedThrough() {
        assertThat(side(box, at(0.9, 3.5, 0), at(0.9, -0.5, 0))).isEqualTo("top");
        assertThat(side(box, at(0, 6, 0), at(0, -6, 0))).isEqualTo("top");
        assertThat(side(box, at(-2.5, 4, 0), at(0, 0, 0))).isEqualTo("top"); // x 는 0.2, y 는 0.25 에 겹친다
        assertThat(side(box, at(-3.5, 4, 0), at(0, 0, 0))).isEqualTo("left"); // x 는 0.43
    }

    @Test
    @DisplayName("이어 붙인 바닥을 걸으면 새 바닥은 어디서 틱이 끊겨도 윗면이다. 뛰어서 이음새 근처에 내려도 같다")
    void walkOnFloor() {
        Part next = part(0, -1, 0, 4, 2, 4); // 윗면 0, x 는 -2 부터
        for (double step : new double[] {0.07, 0.8, 2.5}) {
            // 틱이 끊기는 자리를 조금씩 바꾼다. 블록의 여유(0.15)에만 들어오고 실제로는 겹치지 않은 때도 있다
            for (double x = -3 - step; x < -3 + 0.01; x += 0.01) {
                // 위치는 소수 셋째 자리로 반올림해 온다. 발판이 조금 어긋난 값에 있으면 발이 살짝 파고든 것으로 온다
                for (double feet : new double[] {STOP, -0.0004}) {
                    String side = side(next, at(x, 2 + feet, 0), at(x + step, 2 + feet, 0));
                    if (side != null) assertThat(side).as("x=%s step=%s", x, step).isEqualTo("top");
                }
            }
        }
        assertThat(side(next, at(-3.5, 3, 0), at(-3.1, 2 + STOP, 0))).isEqualTo("top");
        assertThat(side(next, at(-3.1, 2 + STOP, 0), at(-2.9, 2.1, 0))).isEqualTo("top"); // 뛰어오르면서 넘어감
        assertThat(side(next, at(-3.1, 2 + STOP, -1), at(-3.1, 2 + STOP, 1))).isEqualTo("top"); // 옆을 나란히 지남
    }

    @Test
    @DisplayName("이어 붙인 바닥에 뛰어내리거나 이어 붙인 벽에 비스듬히 다가가면, 이음새 근처에서 틱이 끊겨도 이음새의 옆면이 아니다")
    void landNearSeam() {
        Part floor = part(-4, -1, 0, 4, 2, 4); // next 의 왼쪽에 이어 붙임. 윗면 0
        Part next = part(0, -1, 0, 4, 2, 4);
        assertThat(sideNextTo(next, floor, at(-3.9, 3.1, 0), at(-3.1, 2.05, 0))).isEqualTo("top");
        assertThat(sideNextTo(next, floor, at(-3.9, 3.1, 0), at(-3.1, 2.05, 0), at(-2.5, 2 + STOP, 0))).isEqualTo("top");
        assertThat(sideNextTo(next, floor, at(-3.1, 3.1, 0), at(-3.1, 2.05, 0))).isEqualTo("top"); // 제자리에서 뛰었다 내려옴

        // 옆이 비었거나 낮은 바닥이면 정말 옆면에 부딪힌다
        assertThat(side(next, at(-3.9, 3.1, 0), at(-3.1, 2.05, 0))).isEqualTo("left");
        Part low = part(-4, -2, 0, 4, 2, 4);
        assertThat(sideNextTo(next, low, at(-3.9, 3.1, 0), at(-3.1, 2.05, 0))).isEqualTo("left");

        Part wall = part(10, 0, 4, 2, 20, 4);
        Part nextWall = part(10, 0, 8, 2, 20, 4);
        assertThat(sideNextTo(nextWall, wall, at(7.28, 0, 4.364), at(7.935, 0, 4.922))).isEqualTo("left");
    }

    @Test
    @DisplayName("쌓은 벽을 타고 내려오면 아래 블록도 옆면이다. 블록의 윗면 높이에서 틱이 끊겨도 같다")
    void slideDownWall() {
        for (double end = 3.14; end > -1; end -= 0.01) {
            assertThat(side(box, at(-2 - STOP, end + 1.2, 0), at(-2 - STOP, end, 0))).as("y=%s", end).isEqualTo("left");
        }
        assertThat(side(box, at(-2.1, 4, 0), at(-2.1, 2.5, 0))).isEqualTo("left"); // 벽에서 조금 떨어져 있어도
    }

    @Test
    @DisplayName("블록이 움직이면 블록에서 본 움직임으로 정한다. 옆에서 온 블록은 옆면, 옆으로 가는 블록 위에 내리면 윗면이다")
    void movingPart() {
        // 지금 자리만 보면 머리나 발 쪽이 더 얕게 겹쳤다
        assertThat(sideMoved(box, new double[] {4, 0, 0}, at(0.5, 2.5, 0))).isEqualTo("left");
        assertThat(sideMoved(box, new double[] {0, 4, 0}, at(1.8, -2, 0))).isEqualTo("bottom"); // 머리 위로 내려옴
        // 오른쪽으로 달아나지만 뒤에서 더 빠른 블록이 따라잡음
        assertThat(sideMoved(box, new double[] {-4, 0, 0}, at(-1, 0, 0), at(0.5, 0, 0))).isEqualTo("right");
        assertThat(sideMoved(box, new double[] {1.5, 0, 0}, at(-1, 4, 0), at(-1, 3 + STOP, 0))).isEqualTo("top");
    }

    @Test
    @DisplayName("처음부터 겹쳐 있으면 가장 얕게 겹친 면이다. 2D 에서는 앞뒤를 보지 않는다")
    void alreadyInside() {
        assertThat(side(box, at(0.3, 2.8, 0))).isEqualTo("top");
        assertThat(side(box, at(-1.8, 0.5, 0))).isEqualTo("left");
        Part thin = part(0, 0, 0, 3, 3, 0.1);
        assertThat(side(thin, at(-1, 0, -0.2))).isEqualTo("back");
        assertThat(path(at(-1, 0, 0)).touchedSide(thin, thin.position, Room.PLAYER_HALF, TouchDetector.TOUCH_MARGIN, true, List.of())).isEqualTo("left");
    }

    /** 이 길로 움직였을 때 닿은 면. 닿지 않았으면 null */
    private static String side(Part part, double[]... points) {
        MovePath path = path(points);
        if (points.length > 1 && path.firstTouch(part, Room.PLAYER_HALF, TouchDetector.TOUCH_MARGIN) == Double.POSITIVE_INFINITY) return null;
        return path.touchedSide(part, part.position, Room.PLAYER_HALF, TouchDetector.TOUCH_MARGIN, false, List.of());
    }

    private static String sideNextTo(Part part, Part neighbor, double[]... points) {
        return path(points).touchedSide(part, part.position, Room.PLAYER_HALF, TouchDetector.TOUCH_MARGIN, false, List.of(neighbor, part));
    }

    private static String sideMoved(Part part, double[] from, double[]... points) {
        return path(points).touchedSide(part, from, Room.PLAYER_HALF, TouchDetector.TOUCH_MARGIN, false, List.of());
    }

    private static MovePath path(double[]... points) {
        MovePath path = new MovePath();
        path.reset(points[0]);
        for (int i = 1; i < points.length; i++) path.add(points[i]);
        return path;
    }

    private static double[] at(double x, double y, double z) {
        return new double[] {x, y, z};
    }

    private static Part part(double x, double y, double z, double width, double height, double depth) {
        Part part = new Part();
        part.position = at(x, y, z);
        part.size = at(width, height, depth);
        return part;
    }
}
