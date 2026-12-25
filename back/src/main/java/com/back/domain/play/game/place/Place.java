package com.back.domain.play.game.place;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 맵 하나 = 차원(2D/3D) + 배경색 + 블록 목록 + 서버 스크립트. 로블록스의 Place 파일에 해당한다.
 * 에디터와 주고받는 JSON 모양은 데모와 같다. (에디터 화면을 옮길 때 그대로 쓰려고)
 */
public class Place {
    public static final int MAX_PARTS = 2000;
    /** server.js 와 모듈을 모두 합친 글자 수 */
    public static final int MAX_SCRIPT_CHARS = 100_000;
    public static final int MAX_MODULES = 50;
    /** 배경색을 고르지 않은 맵의 하늘색. front/public/studio/engine.js 의 DEFAULT_SKY_COLOR 와 같아야 한다 */
    public static final String DEFAULT_SKY_COLOR = "#bfe3ff";

    /** "3d" 또는 "2d". 2D는 엔진이 같고 카메라·조작만 옆에서 보는 방식으로 바뀐다 */
    public String dimension = "3d";
    /** 맵의 배경(하늘) 색 */
    public String skyColor = DEFAULT_SKY_COLOR;
    /** script 와 함께 기본값을 두지 않는다. 저장 요청에서 빠진 것을 빈 값과 구분해, 있던 내용을 지우지 않고 거절한다 */
    public List<Part> parts;
    /** 서버에서 GraalJS로 실행되는 스크립트(server.js) */
    public String script;
    /** server.js 가 require 로 불러다 쓰는 모듈. 없으면 빈 목록 */
    public List<ScriptModule> modules = new ArrayList<>();

    /** 새 게임의 시작 맵: 바닥판 + 스폰 지점 + 인사하는 스크립트 (로블록스의 Baseplate 템플릿) */
    public static Place template(String dimension) {
        boolean is2d = "2d".equals(dimension);

        Part base = new Part();
        base.id = "base";
        base.name = "Baseplate";
        base.position = new double[]{0, -0.5, 0};
        base.size = new double[]{80, 1, is2d ? 8 : 80};
        base.color = "#5b8c3a";
        base.locked = true; // 다른 블록을 고르려다 바닥을 끌지 않게

        Part spawn = new Part();
        spawn.id = "spawn";
        spawn.name = "SpawnLocation";
        spawn.kind = Part.KIND_SPAWN;
        spawn.position = new double[]{0, 0.25, 0};
        spawn.size = new double[]{6, 0.5, is2d ? 4 : 6};
        spawn.color = "#dfe6e9";

        Place place = new Place();
        place.dimension = is2d ? "2d" : "3d";
        place.parts = new ArrayList<>(List.of(base, spawn));
        place.script = """
                // 서버에서 실행되는 스크립트입니다. (GraalJS)
                players.onJoin((player) => {
                  player.message('어서 오세요, ' + player.name + '님!');
                });
                """;
        return place;
    }

    /** 에디터에서 온 값을 안전한 범위로 맞춘다. script 와 parts 가 있는지는 먼저 확인한 뒤에 부른다 */
    public void normalize() {
        if (!"2d".equals(dimension)) dimension = "3d";
        if (skyColor == null || !skyColor.matches("#[0-9a-fA-F]{6}")) skyColor = DEFAULT_SKY_COLOR;
        modules = modules == null ? new ArrayList<>() : new ArrayList<>(modules);
        parts = new ArrayList<>(parts);
        parts.removeIf(part -> part == null);

        Set<String> ids = new HashSet<>();
        for (Part part : parts) {
            part.normalize();
            // 방 서버와 스크립트는 id로 블록을 찾는다. 비었거나 겹치면 블록이 사라져 보이므로 새로 매긴다.
            if (part.id == null || part.id.isBlank() || part.id.length() > 60 || !ids.add(part.id)) {
                part.id = UUID.randomUUID().toString();
                ids.add(part.id);
            }
            // 2D 맵은 모든 블록이 z=0 평면에 놓인다
            if ("2d".equals(dimension)) part.position[2] = 0;
        }
    }
}
