package com.back.domain.play.game.entity;

public enum GameAppStatus {
    /** 아직 한 번도 발행하지 않음. 주인만 볼 수 있다 */
    DRAFT,
    /** 공개 목록에 보인다 */
    PUBLISHED,
    /** 운영자가 내림. 목록·상세에서 빠지고 다시 발행할 수 없다 */
    HIDDEN
}
