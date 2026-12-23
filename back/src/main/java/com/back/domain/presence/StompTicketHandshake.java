package com.back.domain.presence;

import com.back.domain.play.room.PlayTicket;
import com.back.domain.play.room.PlayTicketService;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.security.Principal;
import java.util.Map;

/**
 * STOMP 연결을 열기 전에 입장권을 확인한다. 입장권이 없거나, 만료됐거나, 이미 썼거나, 게임 방 입장권이면 403으로 거절한다.
 * <p>
 * 확인한 회원 번호를 연결의 사용자(Principal)로 정한다. 그래서 /user/queue/... 로 보낸 메시지가 그 회원에게만 간다.
 */
@Component
public class StompTicketHandshake implements HandshakeInterceptor {
    static final String MEMBER_ID = "memberId";

    private final PlayTicketService tickets;

    public StompTicketHandshake(PlayTicketService tickets) {
        this.tickets = tickets;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String token = UriComponentsBuilder.fromUri(request.getURI()).build().getQueryParams().getFirst("ticket");

        // 확인과 동시에 지운다. 같은 입장권으로 다시 연결할 수 없다
        PlayTicket ticket = tickets.consume(token);
        // 게임 방 입장권은 게임 방에서만 쓴다. 여기서 쓰면 게임 방에 들어갈 입장권이 사라진다
        if (ticket == null || ticket.gameAppId() != null) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        attributes.put(MEMBER_ID, ticket.memberId());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
    }

    /** 입장권에서 꺼낸 회원 번호를 연결의 사용자 이름으로 쓴다 */
    DefaultHandshakeHandler handshakeHandler() {
        return new DefaultHandshakeHandler() {
            @Override
            protected Principal determineUser(ServerHttpRequest request, WebSocketHandler wsHandler,
                                              Map<String, Object> attributes) {
                String memberId = String.valueOf(attributes.get(MEMBER_ID));
                return () -> memberId;
            }
        };
    }
}
