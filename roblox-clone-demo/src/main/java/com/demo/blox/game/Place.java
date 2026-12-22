package com.demo.blox.game;

import java.util.ArrayList;
import java.util.List;

/**
 * 맵 하나 = 블록 목록 + 서버 스크립트 + 설정. 로블록스의 Place 파일에 해당한다.
 *
 * <p>로블록스는 Place 를 인스턴스 트리(Workspace, ServerScriptService ...)로 저장하지만,
 * 데모는 단순하게 "블록 평면 목록 + 스크립트 하나"로 줄였다.
 */
public class Place {

    /** "3d" 또는 "2d". 2D 는 엔진이 같고 카메라·조작만 옆에서 보는 방식으로 바뀐다 */
    public String dimension = "3d";
    public List<Part> parts = new ArrayList<>();
    /** 서버에서 GraalJS 로 실행되는 스크립트. 로블록스의 ServerScriptService 안 Script 에 해당 */
    public String script = "";

    public Place copy() {
        Place p = new Place();
        p.dimension = dimension;
        p.script = script;
        for (Part part : parts) p.parts.add(part.copy());
        return p;
    }

    public void normalize() {
        if (!"2d".equals(dimension)) dimension = "3d";
        if (script == null) script = "";
        if (parts == null) parts = new ArrayList<>();
        int n = 0;
        for (Part part : parts) {
            part.normalize();
            if (part.id == null || part.id.isBlank()) part.id = "p" + (n++) + "_" + System.nanoTime();
            // 2D 맵은 모든 블록이 z=0 평면에 놓인다
            if ("2d".equals(dimension)) part.position[2] = 0;
        }
    }
}
