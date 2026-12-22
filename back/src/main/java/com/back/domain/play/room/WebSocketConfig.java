package com.back.domain.play.room;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final PlaySocketHandler handler;
    private final String frontendBaseUrl;

    // 프론트 주소는 CORS 설정(SecurityConfig)과 같은 값을 쓴다
    public WebSocketConfig(PlaySocketHandler handler, @Value("${FRONTEND_BASE_URL:http://localhost:3000}") String frontendBaseUrl) {
        this.handler = handler;
        this.frontendBaseUrl = frontendBaseUrl;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // 화면(Vercel)에서 서버(Render)로 바로 연결하므로, 우리 프론트 주소에서 온 연결만 받는다.
        // 다른 사이트가 사용자 브라우저를 이용해 몰래 접속하는 것을 막기 위해서다.
        registry.addHandler(handler, "/ws/play").setAllowedOrigins(frontendBaseUrl);
    }
}
