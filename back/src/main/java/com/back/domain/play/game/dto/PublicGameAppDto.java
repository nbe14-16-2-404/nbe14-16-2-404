package com.back.domain.play.game.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * 공개 목록·상세의 게임. {@link GameAppDto}의 값에 지금 플레이 중인 인원을 더한다.
 *
 * @param game         응답에서는 감싸지 않고 바깥에 펼친다
 * @param playingCount 공개 방에 있는 회원 수. 테스트 플레이와 비공개 방은 세지 않는다
 */
public record PublicGameAppDto(@JsonUnwrapped GameAppDto game, int playingCount) {
}
