package com.back.domain.play.game.event;

/** 운영자가 게임을 비공개로 바꿨거나 제작자가 공개를 내렸다. 방 서버가 이 게임의 열린 방을 닫는다. */
public record GameHiddenEvent(long gameAppId) {
}
