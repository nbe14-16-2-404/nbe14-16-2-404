package com.back.domain.play.room;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.NoSuchElementException;

/**
 * 플레이 화면의 웹소켓. 주소: /ws/play?game={게임 id}&name={닉네임}
 * <p>
 * 여기서는 연결을 방에 넘기기만 하고, 실제 처리는 방의 루프 스레드가 한다.
 * 로그인 확인은 아직 없다. WORD-88(웹소켓 입장권)에서 game·name 대신 입장권(ticket)을 받고, 닉네임은 로그인한 회원 것을 쓴다.
 */
@Component
@Slf4j
public class PlaySocketHandler extends TextWebSocketHandler {
    /** 들어갈 수 없는 게임일 때 닫는 이유. 화면이 이 값을 보고 안내한다 */
    static final CloseStatus GAME_NOT_FOUND = CloseStatus.BAD_DATA.withReason("게임이 없거나 아직 발행되지 않았습니다");
    static final CloseStatus DRAFT_NOT_SUPPORTED = CloseStatus.BAD_DATA.withReason("테스트 플레이 방은 아직 열 수 없습니다");

    private static final String ROOM = "room";

    private final RoomManager rooms;

    public PlaySocketHandler(RoomManager rooms) {
        this.rooms = rooms;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        URI uri = session.getUri();
        MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(uri == null ? URI.create("/") : uri).build().getQueryParams();

        long gameAppId;
        try {
            gameAppId = Long.parseLong(query.getFirst("game"));
        } catch (RuntimeException e) {
            session.close(CloseStatus.BAD_DATA.withReason("game 파라미터가 없습니다"));
            return;
        }
        // 초안 방은 게임 주인만 들어가야 하는데, 지금은 누가 접속했는지 모른다. 그래서 WORD-88 전까지는 막는다.
        if ("1".equals(query.getFirst("draft"))) {
            session.close(DRAFT_NOT_SUPPORTED);
            return;
        }

        Room room;
        try {
            room = rooms.join(gameAppId, session, cleanName(query.getFirst("name")));
        } catch (NoSuchElementException e) {
            session.close(GAME_NOT_FOUND);
            return;
        } catch (RuntimeException e) {
            // 맵·비밀키·저장소를 읽다가 실패하면 방을 열지 못한다. 연결은 닫고 서버 로그로 원인을 남긴다.
            log.error("방을 열지 못했습니다: game={}", gameAppId, e);
            session.close(CloseStatus.SERVER_ERROR.withReason("방을 열지 못했습니다"));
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
                // 방이 이미 닫혔다
            }
        }
    }

    /** 다른 사람 화면에 그대로 보이는 값이라 제어 문자와 꺾쇠를 지우고 16자로 자른다. 비어 있으면 임시 이름을 준다. */
    static String cleanName(String raw) {
        String name = raw == null ? "" : decodeOrRaw(raw).strip();
        name = name.replaceAll("[\\p{Cntrl}<>]", "");
        if (name.isEmpty()) name = "Player" + (int) (Math.random() * 9000 + 1000);
        return name.length() > 16 ? name.substring(0, 16) : name;
    }

    /** 잘못된 %인코딩(예: %zz)은 사용자의 입력 실수라 서버 오류로 다루지 않고, 받은 글자 그대로 쓴다. */
    private static String decodeOrRaw(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return raw;
        }
    }
}
