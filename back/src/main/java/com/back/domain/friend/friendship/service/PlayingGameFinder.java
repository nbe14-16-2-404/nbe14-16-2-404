package com.back.domain.friend.friendship.service;

import com.back.domain.friend.friendship.dto.PlayingGameDto;

import java.util.Collection;
import java.util.Map;

/**
 * 회원이 지금 어떤 방에서 플레이 중인지 알려 주는 창구.
 * <p>
 * 방 참가 정보는 방 서버(RoomManager)가 메모리에 들고 있어, 친구 도메인이 방 서버를 직접 알지 않도록 인터페이스로 나눴다.
 * 방 서버 쪽에서 이 인터페이스를 구현한 빈을 등록하면 친구 목록에 "플레이 중인 게임"이 나온다.
 * 구현한 빈이 없으면 아무도 플레이 중이 아닌 것으로 본다. ({@link FriendshipService#findPlayingGames})
 */
public interface PlayingGameFinder {
    /**
     * 넘긴 회원 중 방에 들어가 있는 회원만 골라 플레이 중인 게임을 돌려준다.
     * 친구 목록 한 쪽을 한 번에 물어보므로, 회원마다 따로 조회하지 않게 묶음으로 받는다.
     * <p>
     * 테스트 플레이 방(에디터에서 여는 방)은 남에게 보이면 안 되므로 넣지 않는다.
     *
     * @return 회원 ID → 플레이 중인 게임. 방에 없는 회원은 키가 없다. 아무도 없으면 null이 아니라 빈 맵
     */
    Map<Long, PlayingGameDto> findByMemberIds(Collection<Long> memberIds);
}
