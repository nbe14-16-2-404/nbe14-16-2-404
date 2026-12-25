package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;
import java.util.Collection;
import java.util.regex.Pattern;
import org.springframework.web.socket.TextMessage;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 화면에 보내는 메시지 중 길거나 여러 곳에서 쓰는 것의 모양. 나머지는 Room, TickChanges, ListenedKeys, ScriptLog 가 만든다. 모두 클라이언트 messages.ts 와 같아야 한다 */
final class RoomMessages {

    /** 짝이 없는 서로게이트. 짝이 맞는 이모지는 한 글자로 읽혀 걸리지 않는다 */
    private static final Pattern LONE_SURROGATE = Pattern.compile("\\p{Cs}");

    private final ObjectMapper mapper;

    RoomMessages(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** 반쪽짜리 이모지 글자가 있으면 전송이 실패해 받는 사람이 모두 끊기므로 다른 글자로 바꾼다. */
    static TextMessage toText(ObjectNode msg) {
        return new TextMessage(LONE_SURROGATE.matcher(msg.toString()).replaceAll("\uFFFD"));
    }

    /** 플레이 화면에 보낼 블록. 에디터에서만 쓰는 값은 뺀다 */
    ObjectNode part(Part part) {
        ObjectNode json = mapper.valueToTree(part);
        json.remove("locked");
        return json;
    }

    /** 처음 만나는 플레이어의 모든 것 */
    ObjectNode player(PlayerState p) {
        ObjectNode o = mapper.createObjectNode();
        o.put("id", p.id);
        o.put("name", p.name);
        o.put("color", p.color);
        o.put("transparency", p.transparency);
        o.put("scale", p.bodyScale);
        ArrayNode pos = o.putArray("p");
        for (double v : p.pos) pos.add(v);
        return o;
    }

    /**
     * 틱마다 보내는 플레이어의 자리와 방향
     *
     * @param riding 발판 위의 자리도 알리면 true
     */
    void writePosition(ObjectNode o, PlayerState p, boolean riding) {
        o.put("id", p.id);
        writeRounded(o.putArray("p"), p.pos);
        o.put("r", round(p.yaw));
        if (riding) writeRounded(o.putObject("on").put("id", p.riding.partId()).putArray("o"), p.riding.offset());
    }

    ObjectNode teleport(PlayerState p) {
        ObjectNode m = mapper.createObjectNode();
        m.put("t", "teleport");
        m.put("n", p.seq);
        ArrayNode arr = m.putArray("p");
        for (double v : p.pos) arr.add(v);
        return m;
    }

    /** 순위표 전체 */
    ObjectNode stats(Collection<PlayerState> players) {
        ObjectNode stats = mapper.createObjectNode();
        stats.put("t", "stats");
        ArrayNode rows = stats.putArray("rows");
        for (PlayerState p : players) {
            ObjectNode row = rows.addObject();
            row.put("id", p.id);
            row.put("name", p.name);
            row.set("stats", mapper.valueToTree(p.stats));
        }
        return stats;
    }

    private static void writeRounded(ArrayNode array, double[] values) {
        for (double v : values) array.add(round(v));
    }

    /** 소수 둘째 자리까지 */
    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
