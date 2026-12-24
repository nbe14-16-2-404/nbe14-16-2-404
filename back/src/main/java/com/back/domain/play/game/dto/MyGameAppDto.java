package com.back.domain.play.game.dto;

import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.playcount.PlayCount;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * 내 게임 목록의 게임. {@link GameAppDto}의 값에 주인만 보는 플레이 합계를 더한다.
 *
 * @param game    응답에서는 감싸지 않고 바깥에 펼친다
 * @param plays   플레이한 횟수 (주인 제외)
 * @param players 플레이한 회원 수 (주인 제외)
 */
public record MyGameAppDto(@JsonUnwrapped GameAppDto game, long plays, long players) {
    public MyGameAppDto(GameApp gameApp, PlayCount count) {
        this(new GameAppDto(gameApp), count.plays(), count.players());
    }
}
