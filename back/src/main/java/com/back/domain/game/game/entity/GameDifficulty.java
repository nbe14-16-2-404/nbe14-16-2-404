package com.back.domain.game.game.entity;

/**
 * 봇 난이도. 봇이 내는 단어의 수준을 정한다.
 */
public enum GameDifficulty {
    // 쉬운 단어(DictionaryEntry.isEasy)가 후보에 있으면 그중에서만 고른다.
    // 없으면 낯선 단어(DictionaryEntry.isObscure)를 뺀 후보에서, 그것도 없으면 후보 전체에서 고른다.
    EASY,
    // 후보 전체에서 고른다. 난이도를 고르지 않은 대전의 기본값이다.
    HARD
}
