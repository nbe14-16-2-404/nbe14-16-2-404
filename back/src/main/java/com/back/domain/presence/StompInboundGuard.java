package com.back.domain.presence;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

/**
 * 화면이 보내는 STOMP 메시지를 거른다.
 * <p>
 * 구독은 자기 주소(/user/queue/...)만 허용한다. 브로커 안쪽 주소(/queue/...)를 직접 구독하면
 * 남에게 가는 메시지를 엿볼 수 있으므로 막는다. 화면이 서버로 보내는 메시지(SEND)는 받지 않는다.
 */
@Component
public class StompInboundGuard implements ChannelInterceptor {

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        StompCommand command = accessor.getCommand();

        if (command == StompCommand.SUBSCRIBE) {
            String destination = accessor.getDestination();
            if (destination == null || !destination.startsWith("/user/queue/"))
                throw new MessageDeliveryException("구독할 수 없는 주소입니다: " + destination);
        }
        if (command == StompCommand.SEND)
            throw new MessageDeliveryException("이 연결로는 메시지를 보낼 수 없습니다.");

        return message;
    }
}
