package com.back.domain.play.game.place;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Arrays;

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

    @Schema(description = "맵 안에서 겹치지 않는 값. 비었거나 겹치면 서버가 새로 매긴다.")
    public String id;
    public String name = "Part";
    @Schema(description = "Part 일반 블록, Spawn 플레이어가 나타나는 지점")
    public String kind = KIND_PART;
    @Schema(description = "블록 중심의 [x, y, z]")
    public double[] position = {0, 0, 0};
    @Schema(description = "[가로, 높이, 깊이]")
    public double[] size = {4, 1, 4};
    @Schema(description = "#rrggbb")
    public String color = "#a3a3a3";
    /** 0 = 불투명, 1 = 완전히 투명(안 보임) */
    @Schema(description = "0 불투명 ~ 1 안 보임")
    public double transparency = 0;
    /** false 면 통과할 수 있다. 닿음(Touched) 이벤트는 그래도 발생한다 */
    @Schema(description = "false면 통과할 수 있다. 닿음 이벤트는 그대로 생긴다.")
    public boolean canCollide = true;
    /** 블록 앞뒷면에 쓰이는 글자 (전광판, 이름표). 로블록스의 SurfaceGui + TextLabel 을 단순화한 것. \n 으로 줄바꿈 */
    @Schema(description = "블록 앞뒷면에 쓰이는 글자. 최대 80자")
    public String text = "";

    public Part copy() {
        Part p = new Part();
        p.id = id;
        p.name = name;
        p.kind = kind;
        p.position = position.clone();
        p.size = size.clone();
        p.color = color;
        p.transparency = transparency;
        p.canCollide = canCollide;
        p.text = text;
        return p;
    }

    /** 외부(에디터, 스크립트)에서 온 값을 안전한 범위로 맞춘다. */
    public void normalize() {
        if (name == null || name.isBlank()) name = "Part";
        if (name.length() > 50) name = name.substring(0, 50);
        if (!KIND_SPAWN.equals(kind)) kind = KIND_PART;
        position = vec(position, -5000, 5000, 0);
        size = vec(size, 0.1, 2000, 1);
        if (color == null || !color.matches("#[0-9a-fA-F]{6}")) color = "#a3a3a3";
        if (!(transparency >= 0)) transparency = 0;
        transparency = Math.min(1, transparency);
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
