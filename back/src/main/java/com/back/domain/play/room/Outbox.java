package com.back.domain.play.room;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayDeque;
import java.util.Queue;

/**
 * 한 사람에게 보낼 메시지함. 넣은 순서대로 따로 보내서, 받는 쪽이 느려도 방 루프는 기다리지 않는다.
 * 방 루프에서 바로 보내면, 데이터를 받지 않는 한 사람 때문에 그 방의 모두가 멈춘다.
 */
final class Outbox {
    private static final Logger log = LoggerFactory.getLogger(Outbox.class);

    /**
     * 차례를 기다리는 메시지가 이만큼(바이트) 밀리면 따라오지 못하는 사람으로 보고 연결을 끊는다. 계속 쌓으면 서버 메모리가 부족해진다.
     * 보내는 중인 메시지는 세지 않는다. 처음 보내는 맵은 하나로 이 한도를 넘을 수 있어서, 세면 맵을 받는 동안 끊긴다.
     */
    static final int MAX_PENDING_BYTES = 512 * 1024;

    private final WebSocketSession session;
    private final Queue<WebSocketMessage<?>> queue = new ArrayDeque<>();
    /** queue 에 있는 메시지의 바이트 수. 한도보다 큰 메시지는 빼고 센다 */
    private int pendingBytes;
    /**
     * 한도보다 큰 메시지가 queue 에 있는지. 스크립트가 블록을 한꺼번에 바꾸면 하나로 한도를 넘을 수 있어서, 한 개까지는 받아 준다.
     * 바이트 수에 더하면 바로 다음 틱에서 한도를 넘어 끊기므로 따로 표시한다.
     */
    private boolean largeWaiting;
    private boolean sending;
    private boolean closed;

    Outbox(WebSocketSession session) {
        this.session = session;
    }

    /** 기다리지 않고 바로 돌아온다. */
    void send(WebSocketMessage<?> message) {
        synchronized (this) {
            if (closed) return;
            if (!sending) {
                sending = true;
                Thread.startVirtualThread(() -> drain(message));
                return;
            }
            int bytes = message.getPayloadLength();
            boolean large = bytes > MAX_PENDING_BYTES;
            if (large ? !largeWaiting : pendingBytes + bytes <= MAX_PENDING_BYTES) {
                queue.add(message);
                if (large) largeWaiting = true;
                else pendingBytes += bytes;
                return;
            }
            discard();
        }
        // 퇴장 처리는 웹소켓 close 이벤트가 한다. 끊는 데도 시간이 걸릴 수 있어 따로 한다
        Thread.startVirtualThread(this::disconnect);
    }

    /** 남은 메시지를 버리고 연결을 끊는다. 상대가 응답하지 않으면 끊는 데도 오래 걸려서 기다리지 않는다. */
    void close() {
        synchronized (this) {
            if (closed) return;
            discard();
        }
        Thread.startVirtualThread(this::disconnect);
    }

    private void drain(WebSocketMessage<?> first) {
        WebSocketMessage<?> message = first;
        while (message != null) {
            try {
                session.sendMessage(message);
            } catch (Exception e) {
                // 연결은 살아 있는데 전송만 실패했을 수도 있다. 그대로 두면 화면이 멈춘 채 남으므로 끊는다
                synchronized (this) {
                    discard();
                }
                disconnect();
                return;
            }
            synchronized (this) {
                message = queue.poll();
                if (message == null) sending = false;
                else if (message.getPayloadLength() > MAX_PENDING_BYTES) largeWaiting = false;
                else pendingBytes -= message.getPayloadLength();
            }
        }
    }

    private void discard() {
        closed = true;
        queue.clear();
    }

    private void disconnect() {
        try {
            session.close(CloseStatus.SESSION_NOT_RELIABLE);
        } catch (Exception e) {
            log.debug("느린 연결을 끊지 못했습니다: session={}", session.getId(), e);
        }
    }
}
