package com.back.domain.play.room;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 스크립트가 받는 키(대문자나 숫자)와, 화면에 보여 줄 그 키의 설명. 화면은 이 키만 보낸다. 방의 loop 스레드에서만 쓴다 */
final class ListenedKeys {

    static final int MAX_KEY_LABEL_CHARS = 20;
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");

    private final ObjectMapper mapper;
    /** 등록한 순서대로 */
    private final Set<String> keys = new LinkedHashSet<>();
    /** 그중 아직 화면에 알리지 않은 것 */
    private final Set<String> newKeys = new LinkedHashSet<>();
    /** 모두에게 보여 줄 설명. 설명이 없는 키는 들어 있지 않다 */
    private final Map<String, String> labels = new HashMap<>();
    private boolean labelsDirty;

    ListenedKeys(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    void listen(String key) {
        // 스크립트가 내장 함수를 바꿔 runtime.js 의 검사를 피해도, 화면에 보내는 목록이 끝없이 늘지 않게 한다
        if (!key.matches("[A-Z0-9]")) return;
        if (keys.add(key)) newKeys.add(key);
    }

    boolean contains(String key) {
        return keys.contains(key);
    }

    void setLabel(String key, String label) {
        if (!keys.contains(key)) return;
        String shown = clean(label);
        String before = shown.isEmpty() ? labels.remove(key) : labels.put(key, shown);
        if (!shown.equals(before == null ? "" : before)) labelsDirty = true;
    }

    /** @param label null 이면 따로 정한 설명을 지우고 모두의 설명을 따른다 */
    void setPlayerLabel(PlayerState p, String key, String label) {
        if (!keys.contains(key)) return;
        if (label == null) p.keyLabels.remove(key);
        else p.keyLabels.put(key, clean(label));
        p.keyLabelsDirty = true;
    }

    /** 들어온 플레이어에게 지금까지의 키와 설명을 모두 담아 준다 */
    void writeAll(ObjectNode init, PlayerState p) {
        keys.forEach(init.putArray("keys")::add);
        p.sentKeyLabels = labelsFor(p);
        init.set("keyLabels", p.sentKeyLabels);
    }

    /** 새로 받게 된 키를 담는다. 없으면 아무것도 담지 않는다 */
    void writeNew(ObjectNode tick) {
        if (newKeys.isEmpty()) return;
        newKeys.forEach(tick.putArray("keys")::add);
        newKeys.clear();
    }

    /**
     * 이 플레이어의 화면에 새로 보낼 설명 전체. 스크립트가 매 틱 다시 정해도 마지막으로 보낸 것과 같으면 null 이다.
     * 모두에게 확인한 뒤에는 labelsChecked 를 부른다
     */
    ArrayNode takeChangedLabels(PlayerState p) {
        if (!labelsDirty && !p.keyLabelsDirty) return null;
        p.keyLabelsDirty = false;
        ArrayNode now = labelsFor(p);
        if (now.equals(p.sentKeyLabels)) return null;
        p.sentKeyLabels = now;
        return now;
    }

    void labelsChecked() {
        labelsDirty = false;
    }

    /**
     * 이 플레이어에게 보일 설명을 키를 등록한 순서대로 모두 담는다. 따로 정한 설명이 있으면 모두의 설명 대신 쓴다.
     * {"E": "문 열기"} 모양이면 화면(JS)에서 숫자 키가 앞으로 와 순서가 바뀌므로 배열로 보낸다
     */
    private ArrayNode labelsFor(PlayerState p) {
        ArrayNode list = mapper.createArrayNode();
        for (String key : keys) {
            String label = p.keyLabels.getOrDefault(key, labels.getOrDefault(key, ""));
            if (!label.isEmpty()) list.addObject().put("key", key).put("label", label);
        }
        return list;
    }

    private static String clean(String label) {
        // 아주 긴 글자를 통째로 다듬느라 방이 멈추지 않게 먼저 한 번 자른다
        String line = SPACES.matcher(Room.clip(label, 1000)).replaceAll(" ").strip();
        return Room.clip(line, MAX_KEY_LABEL_CHARS).strip();
    }
}
