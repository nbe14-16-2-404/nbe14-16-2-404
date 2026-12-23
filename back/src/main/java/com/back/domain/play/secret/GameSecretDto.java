package com.back.domain.play.secret;

/**
 * 주인에게 보여 주는 비밀키 정보. 값은 넣지 않는다.
 *
 * @param usable 서버가 값을 풀 수 있는지. false면(암호화 키가 바뀌었거나 없음) 외부 호출에 쓰이지 않으니 값을 다시 등록해야 한다
 */
public record GameSecretDto(String name, boolean usable) {
}
