package com.back.domain.play.game.place;

import java.util.Arrays;
import java.util.Set;

/**
 * 맵을 이루는 블록 하나. 로블록스의 Part 에 해당한다.
 *
 * <p>데모라서 회전 없는 직육면체만 지원한다. 그래서 충돌 판정이 "축에 정렬된 상자(AABB)" 비교만으로 끝난다.
 * position 은 상자의 중심, size 는 가로·세로·깊이 전체 길이다.
 *
 * <p>에디터가 저장하는 데이터이자, 플레이 중 서버가 들고 있는 실시간 상태이기도 하다.
 */
public class Part {

    /** Part: 일반 블록, Spawn: 플레이어가 나타나는 지점 */
    public static final String KIND_PART = "Part";
    public static final String KIND_SPAWN = "Spawn";

    /** Block: 상자, Ball: 공, Cylinder: 세워 둔 원기둥 */
    public static final String SHAPE_BLOCK = "Block";
    private static final Set<String> SHAPES = Set.of(SHAPE_BLOCK, "Ball", "Cylinder");

    /** 그리는 순서는 -10~10. runtime.js 의 layer 검사, front/public/studio/part-limits.js 의 MAX_LAYER 와 같아야 한다 */
    private static final int MAX_LAYER = 10;

    public String id;
    public String name = "Part";
    public String kind = KIND_PART;
    /** 보이는 모양. 충돌과 닿음은 모양과 상관없이 size 크기의 상자로 판정한다 */
    public String shape = SHAPE_BLOCK;
    public double[] position = {0, 0, 0};
    public double[] size = {4, 1, 4};
    public String color = "#a3a3a3";
    /** 0 = 불투명, 1 = 완전히 투명(안 보임) */
    public double transparency = 0;
    /** 2D에서 그리는 순서. 클수록 앞에 보이고, 캐릭터는 0이다. 그리기에만 쓰고 충돌과 닿음에는 영향이 없다. 3D에서는 쓰지 않는다 */
    public int layer = 0;
    /** false 면 통과할 수 있다. 닿음(Touched) 이벤트는 그래도 발생한다 */
    public boolean canCollide = true;
    /** 블록 앞뒷면에 쓰이는 글자 (전광판, 이름표). 로블록스의 SurfaceGui + TextLabel 을 단순화한 것. \n 으로 줄바꿈 */
    public String text = "";
    /** 에디터에서 실수로 고르거나 옮기지 않게 잠근 블록. 플레이에는 영향이 없다 */
    public boolean locked = false;

    public Part copy() {
        Part p = new Part();
        p.id = id;
        p.name = name;
        p.kind = kind;
        p.shape = shape;
        p.position = position.clone();
        p.size = size.clone();
        p.color = color;
        p.transparency = transparency;
        p.layer = layer;
        p.canCollide = canCollide;
        p.text = text;
        p.locked = locked;
        return p;
    }

    /** 외부(에디터, 스크립트)에서 온 값을 안전한 범위로 맞춘다. */
    public void normalize() {
        if (name == null || name.isBlank()) name = "Part";
        if (name.length() > 50) name = name.substring(0, 50);
        if (!KIND_SPAWN.equals(kind)) kind = KIND_PART;
        if (shape == null || !SHAPES.contains(shape)) shape = SHAPE_BLOCK;
        position = vec(position, -5000, 5000, 0);
        size = vec(size, 0.1, 2000, 1);
        if (color == null || !color.matches("#[0-9a-fA-F]{6}")) color = "#a3a3a3";
        if (!(transparency >= 0)) transparency = 0;
        transparency = Math.min(1, transparency);
        layer = Math.clamp(layer, -MAX_LAYER, MAX_LAYER);
        if (text == null) text = "";
        if (text.length() > 80) text = text.substring(0, 80);
    }

    private static double[] vec(double[] v, double min, double max, double fallback) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            double x = v != null && v.length > i ? v[i] : fallback;
            if (!Double.isFinite(x)) x = fallback;
            out[i] = Math.max(min, Math.min(max, x));
        }
        return out;
    }

    @Override
    public String toString() {
        return "Part[" + id + " " + name + " " + Arrays.toString(position) + "]";
    }
}
