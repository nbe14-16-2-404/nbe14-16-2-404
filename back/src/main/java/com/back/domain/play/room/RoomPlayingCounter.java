package com.back.domain.play.room;

import com.back.domain.play.game.service.PlayingCounter;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;

/** 공개 목록·상세의 플레이 인원을 방 서버(RoomManager)에서 센다. */
@Component
public class RoomPlayingCounter implements PlayingCounter {
    private final RoomManager rooms;

    public RoomPlayingCounter(RoomManager rooms) {
        this.rooms = rooms;
    }

    @Override
    public Map<Long, Integer> countPlaying(Collection<Long> gameAppIds) {
        return rooms.countPlaying(gameAppIds);
    }
}
