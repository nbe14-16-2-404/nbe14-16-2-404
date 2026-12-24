package com.back.domain.play.game.service;

import java.util.Collection;
import java.util.Map;

/**
 * 지금 플레이 중인 인원을 알려 주는 창구. 방 서버(room)가 구현한다.
 * 방 서버가 게임(game)을 참조하므로, 여기서 방 서버를 바로 참조하면 서로 물린다.
 */
public interface PlayingCounter {
    /** @return 게임 ID → 공개 방에 있는 회원 수. 아무도 없는 게임은 키가 없다 */
    Map<Long, Integer> countPlaying(Collection<Long> gameAppIds);
}
