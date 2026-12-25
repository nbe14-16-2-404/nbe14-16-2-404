package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;
import tools.jackson.databind.JsonNode;

/** 블록과 캐릭터 상자의 자리 계산. 자리는 모두 [x, y, z] 이다 */
final class Geometry {

    private Geometry() {
    }

    static double sq(double x) {
        return x * x;
    }

    /** 점에서 블록 표면까지의 거리. 블록 안이면 0 */
    static double distance(double[] pos, Part part) {
        double sum = 0;
        for (int i = 0; i < 3; i++) sum += sq(Math.max(0, Math.abs(pos[i] - part.position[i]) - part.size[i] / 2));
        return Math.sqrt(sum);
    }

    static boolean overlaps(double[] center, double[] half, Part part, double margin) {
        for (int i = 0; i < 3; i++) {
            if (Math.abs(center[i] - part.position[i]) >= half[i] + part.size[i] / 2 + margin) return false;
        }
        return true;
    }

    static double[] vec(JsonNode v, double[] fallback) {
        if (!v.isArray() || v.size() != 3) return fallback;
        return new double[] {v.get(0).asDouble(), v.get(1).asDouble(), v.get(2).asDouble()};
    }
}
