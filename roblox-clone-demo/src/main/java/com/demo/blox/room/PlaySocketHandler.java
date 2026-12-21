package com.demo.blox.room;

import java.io.IOException;
import java.net.URI;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 플레이 화면의 웹소켓. 주소: /ws/play?game=1&draft=0&name=닉네임
 *
 * <p>여기서는 연결을 방에 넘기기만 하고, 실제 처리는 방의 루프 스레드가 한다.
 */
@Component
public class PlaySocketHandler extends TextWebSocketHandler {

    private static final String ROOM = "room";

    private final RoomManager rooms;

    public PlaySocketHandler(RoomManager rooms) {
        this.rooms = rooms;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        URI uri = session.getUri();
        MultiValueMap<String, String> q = UriComponentsBuilder.fromUri(uri == null ? URI.create("/") : uri).build().getQueryParams();
        long gameId;
        try {
            gameId = Long.parseLong(q.getFirst("game"));
        } catch (RuntimeException e) {
            session.close(CloseStatus.BAD_DATA.withReason("game 파라미터가 없습니다"));
            return;
        }
        boolean draft = "1".equals(q.getFirst("draft"));
        String name = decode(q.getFirst("name"));

        Room room = rooms.join(gameId, draft, session, name);
        if (room == null) {
            session.close(CloseStatus.BAD_DATA.withReason("게임이 없거나 아직 발행되지 않았습니다"));
            return;
        }
        session.getAttributes().put(ROOM, room);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (session.getAttributes().get(ROOM) instanceof Room room) {
            room.enqueueMessage(session.getId(), message.getPayload());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        if (session.getAttributes().get(ROOM) instanceof Room room) {
            try {
                room.enqueueLeave(session.getId());
            } catch (RuntimeException ignored) {
                // 방이 이미 닫힘
            }
        }
    }

    private static String decode(String raw) {
        String name = raw == null ? "" : java.net.URLDecoder.decode(raw, java.nio.charset.StandardCharsets.UTF_8).strip();
        name = name.replaceAll("[\\p{Cntrl}<>]", "");
        if (name.isEmpty()) name = "Player" + (int) (Math.random() * 9000 + 1000);
        return name.length() > 16 ? name.substring(0, 16) : name;
    }
}
