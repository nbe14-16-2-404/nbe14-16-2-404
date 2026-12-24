package com.back.domain.play.report;

/** 게임을 신고한 이유. 화면의 문구는 프론트(domain/report/api.ts)에 있다. */
public enum GameReportReason {
    /** 부적절한 내용 */
    INAPPROPRIATE,
    /** 괴롭힘·혐오 */
    HARASSMENT,
    /** 개인정보 노출 */
    PRIVACY,
    /** 도배·사기 */
    SPAM,
    /** 제대로 동작하지 않음 */
    BROKEN,
    /** 기타. 자세한 내용이 있어야 한다 */
    OTHER
}
