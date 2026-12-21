package com.back.domain.game.game.entity;

public enum GameEndReason {
    SURRENDER,
    NO_WORD,
    // 사용자가 제한 시간 안에 단어를 내지 못함 (사용자 패배)
    TIMEOUT
}
