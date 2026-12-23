package com.back.domain.play.room;

import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 웹소켓 일회용 입장권을 발급하고 확인한다.
 * <p>
 * 로그인 쿠키는 프론트(Vercel) 주소에 저장돼서, 서버(Render)로 바로 여는 웹소켓에는 실리지 않는다.
 * 그래서 로그인된 REST 요청으로 입장권을 받고, 그 입장권으로 웹소켓에 연결한다. (기획서 v2 검토안 1번)
 * <p>
 * 입장권은 서버 메모리에만 둔다. 30초만 쓸 수 있고 한 번 쓰면 지워지므로, 서버가 다시 켜져도 새로 받으면 된다.
 */
@Service
public class PlayTicketService {
    static final long TTL_MILLIS = 30_000;

    private final SecureRandom random = new SecureRandom();
    private final Map<String, PlayTicket> tickets = new ConcurrentHashMap<>();
    /** 지금 시각(밀리초). 테스트에서 만료를 확인하려고 바꿔 끼운다 */
    LongSupplier clock = System::currentTimeMillis;

    /** 입장권을 발급한다. 권한 확인(로그인, 게임 주인 여부)은 부르는 쪽에서 끝낸 뒤 부른다. */
    public String issue(long memberId, String nickname, Long gameAppId, boolean draft) {
        return issue(memberId, nickname, gameAppId, draft, null);
    }

    /**
     * 입장권을 발급한다. roomId 가 있으면 빈자리를 고르지 않고 그 방으로 들어가는 입장권이다. (같이 하기)
     * 그 방에 친구가 있는지, 자리가 있는지는 부르는 쪽에서 확인한 뒤 부른다.
     */
    public String issue(long memberId, String nickname, Long gameAppId, boolean draft, String roomId) {
        return issue(memberId, nickname, gameAppId, draft, roomId, false);
    }

    /**
     * 입장권을 발급한다. privateRoom 이 true 면 roomId 는 방 코드로 찾은 비공개 방이다.
     * 코드가 맞는지, 자리가 있는지는 부르는 쪽에서 확인한 뒤 부른다.
     */
    public String issue(long memberId, String nickname, Long gameAppId, boolean draft, String roomId, boolean privateRoom) {
        long now = clock.getAsLong();
        // 쓰지 않고 버려진 입장권이 메모리에 쌓이지 않게, 발급할 때마다 만료된 것을 지운다
        tickets.values().removeIf(ticket -> ticket.expiresAt() <= now);

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tickets.put(token, new PlayTicket(memberId, nickname, gameAppId, draft, roomId, privateRoom, now + TTL_MILLIS));
        return token;
    }

    /**
     * 입장권을 쓴다. 없거나, 이미 썼거나, 만료됐으면 null
     * <p>
     * 꺼내기와 지우기를 remove 한 번으로 한다. 따로 하면 같은 입장권으로 동시에 두 번 들어올 수 있다.
     */
    public PlayTicket consume(String token) {
        if (token == null || token.isBlank()) return null;
        PlayTicket ticket = tickets.remove(token);
        if (ticket == null || ticket.expiresAt() <= clock.getAsLong()) return null;
        return ticket;
    }

    /** 메모리에 남아 있는 입장권 수. 테스트에서 만료된 입장권이 정리되는지 본다 */
    int size() {
        return tickets.size();
    }
}
