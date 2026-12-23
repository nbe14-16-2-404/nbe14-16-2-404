package com.back.domain.play.room;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayDeque;
import java.util.Queue;

/**
 * 한 사람에게 보낼 메시지함. 넣은 순서대로 따로 보내서, 받는 쪽이 느려도 방 루프는 기다리지 않는다.
 * 방 루프에서 바로 보내면, 데이터를 받지 않는 한 사람 때문에 그 방의 모두가 멈춘다.
 */
final class Outbox {
    private static final Logger log = LoggerFactory.getLogger(Outbox.class);

    /** 이만큼 밀리면 따라오지 못하는 사람으로 보고 연결을 끊는다. 계속 쌓으면 서버 메모리가 부족해진다 */
    static final int MAX_PENDING_CHARS = 512 * 1024;

    private final WebSocketSession session;
    private final Queue<TextMessage> queue = new ArrayDeque<>();
    /** 보내는 중인 메시지까지 더한 글자 수 */
    private int pendingChars;
    private boolean sending;
    private boolean closed;

    Outbox(WebSocketSession session) {
        this.session = session;
    }

    /** 기다리지 않고 바로 돌아온다. */
    void send(TextMessage message) {
        synchronized (this) {
            if (closed) return;
            // 맵이 크면 첫 메시지 하나가 한도보다 클 수 있으므로, 밀린 것이 없으면 크기와 상관없이 보낸다
            if (pendingChars == 0 || pendingChars + message.getPayloadLength() <= MAX_PENDING_CHARS) {
                queue.add(message);
                pendingChars += message.getPayloadLength();
                if (!sending) {
                    sending = true;
                    Thread.startVirtualThread(this::drain);
                }
                return;
            }
            discard();
        }
        // 퇴장 처리는 웹소켓 close 이벤트가 한다. 끊는 데도 시간이 걸릴 수 있어 따로 한다
        Thread.startVirtualThread(this::disconnect);
    }

    private void drain() {
        while (true) {
            TextMessage message;
            synchronized (this) {
                message = queue.poll();
                if (message == null) {
                    sending = false;
                    return;
                }
            }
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
                pendingChars -= message.getPayloadLength();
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
