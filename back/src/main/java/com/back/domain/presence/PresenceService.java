package com.back.domain.presence;

import com.back.domain.friend.friendship.service.FriendshipService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 누가 접속해 있는지(온라인) 서버 메모리에 들고, 바뀌면 접속해 있는 친구에게 알린다.
 * <p>
 * 한 회원이 탭을 여러 개 열 수 있으므로 연결 수를 센다. 첫 연결이 생기면 ONLINE, 마지막 연결이 끊기면 OFFLINE을 보낸다.
 * 서버가 다시 켜지면 모두 끊기고, 화면이 다시 연결하면서 다시 채워진다.
 */
@Slf4j
@Service
public class PresenceService {
    static final String DESTINATION = "/queue/presence";

    /** 연결(STOMP 세션) → 회원. 같은 연결이 두 번 끊겼다고 알려 와도 한 번만 세려고 둔다 */
    private final Map<String, Long> memberBySession = new ConcurrentHashMap<>();
    /** 회원 → 열려 있는 연결 수. 0이 되면 지운다 */
    private final Map<Long, Integer> connections = new ConcurrentHashMap<>();
    /**
     * 회원마다 연결 수 변경과 알림을 차례대로 하려고 쓰는 잠금. (새로고침처럼 끊김과 연결이 겹쳐도 순서가 뒤바뀌지 않게)
     * 접속한 적 있는 회원마다 작은 객체 하나라 지우지 않는다.
     */
    private final Map<Long, Object> locks = new ConcurrentHashMap<>();

    private final FriendshipService friendshipService;
    private final SimpMessagingTemplate messaging;

    public PresenceService(FriendshipService friendshipService, SimpMessagingTemplate messaging) {
        this.friendshipService = friendshipService;
        this.messaging = messaging;
    }

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        Principal user = event.getUser();
        String sessionId = StompHeaderAccessor.wrap(event.getMessage()).getSessionId();
        if (user == null || sessionId == null) return;
        connected(sessionId, Long.parseLong(user.getName()));
    }

    @EventListener
    public void onDisconnected(SessionDisconnectEvent event) {
        disconnected(event.getSessionId());
    }

    /** 연결이 생겼다. 그 회원의 첫 연결이면 친구에게 ONLINE을 알린다 */
    public void connected(String sessionId, long memberId) {
        if (memberBySession.putIfAbsent(sessionId, memberId) != null) return;
        synchronized (lockOf(memberId)) {
            int count = connections.merge(memberId, 1, Integer::sum);
            if (count == 1) notifyFriends(memberId);
        }
    }

    /** 연결이 끊겼다. 그 회원의 마지막 연결이면 친구에게 OFFLINE을 알린다 */
    public void disconnected(String sessionId) {
        Long memberId = memberBySession.remove(sessionId);
        if (memberId == null) return;
        synchronized (lockOf(memberId)) {
            Integer left = connections.computeIfPresent(memberId, (id, count) -> count == 1 ? null : count - 1);
            if (left == null) notifyFriends(memberId);
        }
    }

    private Object lockOf(long memberId) {
        return locks.computeIfAbsent(memberId, id -> new Object());
    }

    public boolean isOnline(long memberId) {
        return connections.containsKey(memberId);
    }

    /** 넘긴 회원 중 접속해 있는 회원. 친구 목록 한 쪽을 한 번에 물어본다 */
    public Set<Long> findOnline(Collection<Long> memberIds) {
        return memberIds.stream().filter(connections::containsKey).collect(Collectors.toSet());
    }

    /**
     * 그 회원의 지금 상태를 접속해 있는 친구에게만 보낸다. 그 회원의 잠금 안에서 부른다.
     * 친구를 DB에서 찾는 사이 상태가 또 바뀌었을 수 있어, 보내기 직전의 상태로 보낸다.
     * 접속 상태는 덧붙이는 정보라, 실패해도 연결은 막지 않고 로그만 남긴다.
     * (접속하지 않은 친구는 친구 목록을 열 때 online 값으로 받는다)
     */
    private void notifyFriends(long memberId) {
        try {
            List<Long> friendIds = friendshipService.findFriendIds(memberId);
            PresenceStatus status = isOnline(memberId) ? PresenceStatus.ONLINE : PresenceStatus.OFFLINE;
            PresenceDto message = new PresenceDto(memberId, status);
            for (long friendId : friendIds) {
                if (isOnline(friendId))
                    messaging.convertAndSendToUser(String.valueOf(friendId), DESTINATION, message);
            }
        } catch (RuntimeException e) {
            log.warn("친구에게 접속 상태를 알리지 못했습니다: memberId={}", memberId, e);
        }
    }
}
