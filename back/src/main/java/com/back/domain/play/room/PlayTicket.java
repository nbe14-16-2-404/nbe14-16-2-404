package com.back.domain.play.room;

/**
 * 웹소켓 입장권 한 장. 누가(회원), 어디에(게임·방·테스트 플레이 여부) 들어가는지를 담는다.
 * <p>
 * 웹소켓 주소의 다른 값(game·draft·name)은 믿지 않고, 이 안의 값으로만 입장한다.
 *
 * @param gameAppId 들어갈 게임. DM처럼 게임 방이 아닌 연결용 입장권이면 null
 * @param draft     테스트 플레이(초안) 방이면 true. 발급할 때 게임 주인인지 확인했다
 * @param roomId      특정 방에 들어갈 때 쓴다(같이 하기·비공개 방). null 이면 빈자리가 있는 방에 자동 배정된다
 * @param privateRoom roomId 가 비공개 방(방 코드로 받은 입장권)이면 true, 같이 하기면 false
 * @param expiresAt   이 시각(밀리초)이 지나면 쓸 수 없다
 */
public record PlayTicket(long memberId, String nickname, Long gameAppId, boolean draft, String roomId, boolean privateRoom,
                         long expiresAt) {
}
