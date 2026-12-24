package com.back.domain.play.playcount;

/**
 * 게임 하나의 플레이 합계.
 *
 * @param plays   플레이한 횟수
 * @param players 플레이한 회원 수
 */
public record PlayCount(long gameAppId, long plays, long players) {
}
