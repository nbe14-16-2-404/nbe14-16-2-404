package com.back.domain.play.room;

import com.back.domain.play.playcount.PlayCountService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PongMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.util.NoSuchElementException;

/**
 * 플레이 화면의 웹소켓. 주소: /ws/play?ticket={입장권}
 * <p>
 * 입장권은 로그인된 REST 요청(POST /api/v1/ws-tickets)으로 받는다. 30초 동안 1번만 쓸 수 있다.
 * 누가(회원·닉네임) 어느 게임의 어떤 방(공개·테스트 플레이·비공개)에 들어가는지는 입장권에서만 꺼낸다.
 * 주소에 game·draft·name 을 붙여 와도 무시한다.
 * <p>
 * 여기서는 연결을 방에 넘기기만 하고, 실제 처리는 방의 루프 스레드가 한다.
 * 다른 사이트에서 오는 연결은 WebSocketConfig 의 Origin 검사가 막는다.
 */
@Component
@Slf4j
public class PlaySocketHandler extends TextWebSocketHandler {
    // 화면(front 의 reconnect.ts)은 1007·1008 로 닫히면 거절로 보고 다시 연결하지 않는다.
    // 다시 연결하면 들어갈 수도 있는 이유에는 4000번대(앱이 정해 쓰는 번호)를 준다.

    /** 입장권이 없거나, 만료됐거나, 이미 쓴 입장권일 때 닫는 이유. 화면은 새 입장권을 받아 다시 연결한다 */
    static final CloseStatus TICKET_INVALID = new CloseStatus(4001, "입장권이 없거나 만료되었습니다. 다시 받아 주세요");
    /** 들어갈 수 없는 게임일 때 닫는 이유. 화면이 이 값을 보고 안내한다 */
    static final CloseStatus GAME_NOT_FOUND = CloseStatus.BAD_DATA.withReason("게임이 없거나 아직 발행되지 않았습니다");
    /** 게임이 담기지 않은 입장권(DM 등 다른 연결용)으로 게임 방에 들어오려 할 때 닫는 이유 */
    static final CloseStatus NOT_GAME_TICKET = CloseStatus.BAD_DATA.withReason("게임 방 입장권이 아닙니다");
    /** 같이 하기로 들어가려던 방이 입장권을 받은 뒤 닫혔을 때 */
    static final CloseStatus ROOM_GONE = CloseStatus.BAD_DATA.withReason("친구가 있던 방이 닫혔습니다");
    /** 방 코드로 들어가려던 비공개 방이 입장권을 받은 뒤 닫혔을 때 */
    static final CloseStatus PRIVATE_ROOM_GONE = CloseStatus.BAD_DATA.withReason("비공개 방이 닫혔습니다");
    /** 같이 하기·방 코드로 들어가려던 방이 입장권을 받은 뒤 꽉 찼을 때. 끊긴 내 옛 연결이 자리를 차지한 것일 수 있다 */
    static final CloseStatus ROOM_FULL = new CloseStatus(4002, "방이 꽉 찼습니다");

    private static final String ROOM = "room";
    /** 플레이 횟수를 세는 연결(발행본)에만 넣는 입장권 */
    private static final String COUNTED_TICKET = "countedTicket";

    private final RoomManager rooms;
    private final PlayTicketService tickets;
    private final PlayCountService playCountService;

    public PlaySocketHandler(RoomManager rooms, PlayTicketService tickets, PlayCountService playCountService) {
        this.rooms = rooms;
        this.tickets = tickets;
        this.playCountService = playCountService;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        URI uri = session.getUri();
        MultiValueMap<String, String> query = UriComponentsBuilder.fromUri(uri == null ? URI.create("/") : uri).build().getQueryParams();

        // 확인과 동시에 지운다. 같은 입장권으로 다시 들어올 수 없다
        PlayTicket ticket = tickets.consume(query.getFirst("ticket"));
        if (ticket == null) {
            session.close(TICKET_INVALID);
            return;
        }
        // DM 등 게임 방이 아닌 연결용 입장권으로는 게임 방에 들어올 수 없다
        if (ticket.gameAppId() == null) {
            session.close(NOT_GAME_TICKET);
            return;
        }

        Room room;
        try {
            String name = cleanName(ticket.nickname());
            // 같이 하기·방 코드 입장권이면 그 방으로, 아니면 빈자리가 있는 방으로 들어간다
            room = ticket.roomId() != null
                    ? rooms.joinRoom(ticket.gameAppId(), ticket.roomId(), ticket.privateRoom(), session, name, ticket.memberId())
                    : rooms.join(ticket.gameAppId(), ticket.draft(), session, name, ticket.memberId());
        } catch (RoomManager.RoomGoneException e) {
            session.close(ticket.privateRoom() ? PRIVATE_ROOM_GONE : ROOM_GONE);
            return;
        } catch (RoomManager.RoomFullException e) {
            session.close(ROOM_FULL);
            return;
        } catch (NoSuchElementException e) {
            // 입장권을 받은 뒤 30초 사이에 게임이 비공개 처리됐거나 지워졌다
            session.close(GAME_NOT_FOUND);
            return;
        } catch (RuntimeException e) {
            // 맵·비밀키·저장소를 읽다가 실패하면 방을 열지 못한다. 연결은 닫고 서버 로그로 원인을 남긴다.
            log.error("방을 열지 못했습니다: game={}, draft={}", ticket.gameAppId(), ticket.draft(), e);
            session.close(CloseStatus.SERVER_ERROR.withReason("방을 열지 못했습니다"));
            return;
        }
        session.getAttributes().put(ROOM, room);
        if (!ticket.draft()) {
            session.getAttributes().put(COUNTED_TICKET, ticket);
            playCountService.record(ticket.gameAppId(), ticket.memberId());
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if (session.getAttributes().get(ROOM) instanceof Room room) {
            room.enqueueMessage(session.getId(), message.getPayload());
        }
    }

    /** 방이 보낸 ping 의 답. 브라우저가 알아서 보낸다 */
    @Override
    protected void handlePongMessage(WebSocketSession session, PongMessage message) {
        if (session.getAttributes().get(ROOM) instanceof Room room) {
            room.enqueuePong(session.getId());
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
        if (session.getAttributes().get(COUNTED_TICKET) instanceof PlayTicket ticket) {
            playCountService.recordLeave(ticket.gameAppId(), ticket.memberId());
        }
    }

    /** 다른 사람 화면에 그대로 보이는 값이라 제어 문자와 꺾쇠를 지우고 16자로 자른다. 비어 있으면 임시 이름을 준다. */
    static String cleanName(String raw) {
        String name = raw == null ? "" : raw.strip();
        name = name.replaceAll("[\\p{Cntrl}<>]", "");
        if (name.isEmpty()) name = "Player" + (int) (Math.random() * 9000 + 1000);
        return name.length() > 16 ? name.substring(0, 16) : name;
    }
}
