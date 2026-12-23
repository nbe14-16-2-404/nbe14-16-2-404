package com.back.domain.presence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * DM 수신과 친구 접속 상태에 쓰는 STOMP 연결. (기획서 v2 아키텍처: 게임 방은 /ws/play, DM·접속 상태는 STOMP)
 * <p>
 * 주소는 /ws/stomp?ticket={입장권}이다. 게임 방처럼 로그인 쿠키가 실리지 않으므로 입장권으로 누구인지 확인한다.
 * 게임 방 입장권(게임이 담긴 것)으로는 연결할 수 없고, 게임 없이 받은 입장권만 쓴다.
 * <p>
 * 받는 곳은 회원별 주소(/user/queue/...)뿐이다. 지금은 서버가 보내기만 하고, 화면이 보내는 메시지는 받지 않는다.
 * (화면이 STOMP로 보내야 하는 기능이 생기면 /app 주소를 열고 StompInboundGuard 의 검사를 넓힌다)
 */
@Configuration
@EnableWebSocketMessageBroker
public class StompConfig implements WebSocketMessageBrokerConfigurer {
    private static final long HEARTBEAT_MILLIS = 10_000;

    private final StompTicketHandshake ticketHandshake;
    private final StompInboundGuard inboundGuard;
    private final String frontendBaseUrl;

    // 프론트 주소는 CORS 설정(SecurityConfig), 게임 방(WebSocketConfig)과 같은 값을 쓴다
    public StompConfig(StompTicketHandshake ticketHandshake, StompInboundGuard inboundGuard,
                       @Value("${FRONTEND_BASE_URL:http://localhost:3000}") String frontendBaseUrl) {
        this.ticketHandshake = ticketHandshake;
        this.inboundGuard = inboundGuard;
        this.frontendBaseUrl = frontendBaseUrl;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // 우리 프론트 주소에서 온 연결만 받는다. 다른 사이트가 사용자 브라우저를 이용해 몰래 접속하는 것을 막는다.
        registry.addEndpoint("/ws/stomp")
                .setAllowedOrigins(frontendBaseUrl)
                .addInterceptors(ticketHandshake)
                .setHandshakeHandler(ticketHandshake.handshakeHandler());
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // 서버 메모리의 간단한 브로커. 서버가 1대(Render)라 외부 브로커가 필요 없다.
        // 10초마다 서로 신호를 주고받아, 노트북을 덮는 등 조용히 끊긴 연결도 오프라인으로 정리되게 한다.
        ThreadPoolTaskScheduler heartbeat = new ThreadPoolTaskScheduler();
        heartbeat.setPoolSize(1);
        heartbeat.setThreadNamePrefix("stomp-heartbeat-");
        heartbeat.setDaemon(true);
        heartbeat.initialize();
        registry.enableSimpleBroker("/queue")
                .setHeartbeatValue(new long[]{HEARTBEAT_MILLIS, HEARTBEAT_MILLIS})
                .setTaskScheduler(heartbeat);
        registry.setUserDestinationPrefix("/user");
        // 한 사람에게 보내는 메시지가 보낸 순서대로 도착하게 한다. (ONLINE 뒤에 OFFLINE이 앞질러 가지 않게)
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(inboundGuard);
    }
}
