package com.back.domain.play.room;

import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 테스트 플레이 방에서 만드는 사람에게 보여 줄 스크립트의 print 와 오류. 너무 많이 쓰면 버린다. 방의 loop 스레드에서만 쓴다 */
final class ScriptLog {

    static final int MAX_LOGS_PER_SEC = 20;
    static final int MAX_EARLY_LOGS = 50;
    /** print 가 위의 한도를 다 채워도 오류는 보이게, 오류만 더 쓸 수 있는 자리 */
    static final int EXTRA_ERROR_LOGS = 10;

    private final ObjectMapper mapper;
    /** 첫 사람이 들어오기 전에 스크립트가 남긴 로그. 스크립트가 먼저 실행되므로, 모아 두지 않으면 시작할 때 난 오류를 만드는 사람이 못 본다 */
    private final List<ObjectNode> early = new ArrayList<>();
    private long windowStart;
    private int logsInWindow;

    ScriptLog(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 아직 볼 사람이 없을 때의 로그. 시작 스크립트는 1초 안에 끝나므로 초당 제한을 걸지 않고 전체 개수만 제한한다 */
    void keep(String level, String text) {
        if (early.size() < MAX_EARLY_LOGS + extra(level)) early.add(message(level, text));
    }

    /** 모아 둔 로그를 꺼내고 비운다 */
    List<ObjectNode> takeEarly() {
        List<ObjectNode> taken = List.copyOf(early);
        early.clear();
        return taken;
    }

    /** @return 보낼 메시지. 초당 한도를 넘었으면 null */
    ObjectNode limit(String level, String text, long now) {
        if (now - windowStart > 1000) {
            windowStart = now;
            logsInWindow = 0;
        }
        if (logsInWindow >= MAX_LOGS_PER_SEC + extra(level)) return null;
        logsInWindow++;
        return message(level, text);
    }

    private static int extra(String level) {
        return "error".equals(level) ? EXTRA_ERROR_LOGS : 0;
    }

    private ObjectNode message(String level, String text) {
        return mapper.createObjectNode().put("t", "log").put("level", level).put("text", Room.clip(text, 500));
    }
}
