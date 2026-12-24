package com.back.domain.play.datastore;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * 열려 있는 저장소 하나 (게임 + 테스트/공개 구분마다 하나). 로블록스의 DataStore에 해당한다.
 * <p>
 * get/set/remove는 메모리만 만지고 바로 돌아온다. 방 루프(초당 20번)에서 부르는데, 여기서 DB를 기다리면
 * 그 방의 모든 플레이어가 멈추기 때문이다. DB 저장은 다른 스레드가 바뀐 키만 모아서 한다.
 * 대신 서버가 갑자기 죽으면 아직 저장하지 못한 마지막 변경은 사라질 수 있다.
 */
public final class DataStore {
    public static final int MAX_KEYS = 1000;
    public static final int MAX_KEY_CHARS = 100;
    public static final int MAX_VALUE_CHARS = 4000;
    /** DB가 끊긴 동안 새 키를 저장하고 지우기를 되풀이하면, 지웠다는 기록이 메모리에 끝없이 쌓인다. 여기까지만 쌓는다. */
    static final int MAX_UNSAVED = MAX_KEYS * 2;

    private final Map<String, String> values;
    private final Consumer<Map<String, String>> writer;
    private final Executor executor;

    /** 아직 DB에 쓰지 않은 변경. 값이 null이면 지운 키다 */
    private Map<String, String> dirty = new HashMap<>();
    private boolean flushScheduled;
    /** DB에 쓰고 있는 변경의 수. 실패하면 dirty로 돌아온다 */
    private int writing;
    /** 저장 순서가 뒤바뀌지 않게, DB 저장은 한 번에 하나만 한다. */
    private final Object writeLock = new Object();

    /** @param writer 바뀐 키 → JSON을 DB에 쓴다. 값이 null인 키는 지운다 */
    DataStore(Map<String, String> loaded, Consumer<Map<String, String>> writer, Executor executor) {
        this.values = new HashMap<>(loaded);
        this.writer = writer;
        this.executor = executor;
    }

    /** @return 저장된 JSON. 없으면 null */
    public synchronized String get(String key) {
        return values.get(key);
    }

    /** @return 받아들였으면 null, 아니면 실패 이유 (HostApi.storeSet 약속과 같다) */
    public synchronized String set(String key, String json) {
        if (key.isEmpty() || key.length() > MAX_KEY_CHARS) return "키는 1~" + MAX_KEY_CHARS + "자여야 합니다";
        if (json.length() > MAX_VALUE_CHARS) return "값이 너무 큽니다 (최대 " + MAX_VALUE_CHARS + "자)";
        boolean isNew = !values.containsKey(key);
        if (isNew && values.size() >= MAX_KEYS) return "저장소 키 개수 한도(" + MAX_KEYS + ")를 넘었습니다";
        // 이미 있는 키는 MAX_KEYS개뿐이라, 값을 고치게 두어도 밀린 변경이 끝없이 늘지 않는다
        if (isNew && !dirty.containsKey(key) && dirty.size() + writing >= MAX_UNSAVED) {
            scheduleFlush(); // 앞의 저장이 실패했으면 다시 시도할 계기가 여기뿐일 수 있다
            return "저장이 밀려 있습니다. 잠시 뒤에 다시 저장해 주세요";
        }

        values.put(key, json);
        changed(key, json);
        return null;
    }

    /** 없는 키면 아무 일도 하지 않는다. */
    public synchronized void remove(String key) {
        if (values.remove(key) != null) changed(key, null);
    }

    private void changed(String key, String json) {
        dirty.put(key, json);
        scheduleFlush();
    }

    private void scheduleFlush() {
        if (flushScheduled) return;
        flushScheduled = true;
        executor.execute(this::flush);
    }

    /** 아직 저장하지 않은 변경을 DB에 쓴다. 실패하면 다음 저장 때 다시 시도하도록 남겨 둔다. */
    void flush() {
        synchronized (writeLock) {
            Map<String, String> batch;
            synchronized (this) {
                flushScheduled = false;
                if (dirty.isEmpty()) return;
                batch = dirty;
                dirty = new HashMap<>();
                writing = batch.size();
            }
            try {
                writer.accept(batch);
                finishWriting(Map.of());
            } catch (RuntimeException e) {
                finishWriting(batch);
                throw e;
            }
        }
    }

    /** @param failed 저장하지 못해 다시 써야 하는 값 */
    private synchronized void finishWriting(Map<String, String> failed) {
        // 그사이 새로 바뀐 값이 있으면 새 값을 지킨다. putIfAbsent는 지운 키(null)를 없는 것으로 보고 옛 값을 되살린다
        failed.forEach((key, json) -> {
            if (!dirty.containsKey(key)) dirty.put(key, json);
        });
        writing = 0;
    }

    /** 저장하지 못한 변경을 버린다. 저장하는 중이면 끝날 때까지 기다리므로, 돌아온 뒤에는 더 쓰지 않는다. */
    void discardUnsaved() {
        synchronized (writeLock) {
            synchronized (this) {
                dirty.clear();
            }
        }
    }

    /** 지금 들어 있는 모든 값. 키 → JSON */
    synchronized Map<String, String> entries() {
        return Map.copyOf(values);
    }

    /**
     * 모든 값을 비운다. 방이 열려 있어도 된다. 스크립트가 그 뒤에 저장한 값은 새로 남는다.
     *
     * @param deleteSaved DB에 저장된 값을 지우는 일. 실패하면 메모리의 값도 그대로 둔다
     */
    void clear(Runnable deleteSaved) {
        synchronized (writeLock) { // 저장하는 중이면 기다린다. 그러지 않으면 지운 값이 다시 저장될 수 있다
            deleteSaved.run();
            synchronized (this) {
                values.clear();
                dirty.clear();
            }
        }
    }

    /** 모든 변경이 DB에 들어갔는지. 저장하는 중이면 false */
    synchronized boolean isSaved() {
        return dirty.isEmpty() && writing == 0;
    }
}
