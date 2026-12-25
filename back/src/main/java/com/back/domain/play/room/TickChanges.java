package com.back.domain.play.room;

import com.back.domain.play.game.place.Part;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 지난 틱 뒤로 바뀌었는데 아직 모두의 화면에 알리지 않은 것. 한 틱에 여러 번 바뀌어도 마지막 값만 한 번 보낸다. 방의 loop 스레드에서만 쓴다 */
final class TickChanges {

    private final Set<String> parts = new LinkedHashSet<>();
    private final Set<String> removedParts = new LinkedHashSet<>();
    /** 새로 클릭을 받게 된 블록 */
    private final Set<String> clickableParts = new LinkedHashSet<>();
    private final Set<String> recoloredPlayers = new LinkedHashSet<>();
    private final Set<String> fadedPlayers = new LinkedHashSet<>();
    private final Set<String> resizedPlayers = new LinkedHashSet<>();

    void partChanged(String partId) {
        parts.add(partId);
    }

    void partRemoved(String partId) {
        parts.remove(partId);
        clickableParts.remove(partId);
        removedParts.add(partId);
    }

    void partClickable(String partId) {
        clickableParts.add(partId);
    }

    void playerRecolored(String playerId) {
        recoloredPlayers.add(playerId);
    }

    void playerFaded(String playerId) {
        fadedPlayers.add(playerId);
    }

    void playerResized(String playerId) {
        resizedPlayers.add(playerId);
    }

    /** 바뀐 것을 tick 에 담고 비운다. 바뀐 것이 없는 항목은 담지 않는다 */
    void writeTo(ObjectNode tick, Map<String, Part> allParts, Map<String, PlayerState> players, RoomMessages messages) {
        writePlayers(tick, "colors", recoloredPlayers, players, (o, p) -> o.put("color", p.color));
        writePlayers(tick, "transparencies", fadedPlayers, players, (o, p) -> o.put("transparency", p.transparency));
        writePlayers(tick, "scales", resizedPlayers, players, (o, p) -> o.put("scale", p.bodyScale));
        if (!parts.isEmpty()) {
            ArrayNode changed = tick.putArray("parts");
            for (String id : parts) {
                Part part = allParts.get(id);
                if (part != null) changed.add(messages.part(part));
            }
            parts.clear();
        }
        writeIds(tick, "removed", removedParts);
        writeIds(tick, "clickable", clickableParts);
    }

    /** 그 사이 나간 플레이어는 뺀다 */
    private static void writePlayers(ObjectNode tick, String field, Set<String> ids, Map<String, PlayerState> players,
                                     BiConsumer<ObjectNode, PlayerState> value) {
        if (ids.isEmpty()) return;
        ArrayNode list = tick.putArray(field);
        for (String id : ids) {
            PlayerState p = players.get(id);
            if (p != null) value.accept(list.addObject().put("id", id), p);
        }
        ids.clear();
    }

    private static void writeIds(ObjectNode tick, String field, Set<String> ids) {
        if (ids.isEmpty()) return;
        ids.forEach(tick.putArray(field)::add);
        ids.clear();
    }
}
