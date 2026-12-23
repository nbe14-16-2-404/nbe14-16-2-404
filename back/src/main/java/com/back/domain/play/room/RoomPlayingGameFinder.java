package com.back.domain.play.room;

import com.back.domain.friend.friendship.dto.PlayingGameDto;
import com.back.domain.friend.friendship.service.PlayingGameFinder;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;

/**
 * 친구 목록의 "플레이 중인 게임"을 방 서버(RoomManager)에서 찾아 준다.
 * <p>
 * RoomManager가 직접 PlayingGameFinder를 구현하지 않고 따로 둔 이유: 친구 목록 테스트가 PlayingGameFinder를
 * 가짜(@MockitoBean)로 바꿔 끼우는데, RoomManager가 구현하면 방 서버 전체가 가짜로 바뀐다.
 */
@Component
public class RoomPlayingGameFinder implements PlayingGameFinder {
    private final RoomManager rooms;

    public RoomPlayingGameFinder(RoomManager rooms) {
        this.rooms = rooms;
    }

    @Override
    public Map<Long, PlayingGameDto> findByMemberIds(Collection<Long> memberIds) {
        return rooms.findPlayingGames(memberIds);
    }
}
