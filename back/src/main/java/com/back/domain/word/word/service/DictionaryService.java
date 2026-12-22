package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;

import java.util.List;
import java.util.Optional;

/**
 * 사전에서 단어를 조회하는 창구.
 * 구현을 바꿔 끼울 수 있게 인터페이스로 둔다.
 * 구현은 둘이다: 하드코딩한 단어로 동작하는 FakeDictionaryService, 표준국어대사전 Open API를 부르는 StdictDictionaryService.
 * 어느 쪽을 쓸지는 사전 API 키가 있는지에 따라 DictionaryConfig가 고른다.
 * <p>
 * 트랜잭션 밖에서 부른다. 실제 사전은 외부 HTTP라 최대 수십 초가 걸리는데, 트랜잭션 안에서 부르면 그동안 DB 연결과 잠금을 붙잡는다.
 * 또 동시 요청과 같은 단어를 저장하다 충돌하면 다시 시도하는데, 이 재시도는 바깥 트랜잭션이 없을 때만 동작한다. (WORD-59)
 */
public interface DictionaryService {
    /**
     * 단어를 사전에서 찾는다. 명사만 돌려준다.
     * 사전에 없는 단어를 입력하는 것은 게임에서 흔한 일이라, 예외를 던지지 않고 빈 Optional을 돌려준다.
     *
     * <p>
     * 입력 정리는 호출하는 쪽의 책임이다. 구현은 name을 다듬지 않고 받은 그대로 찾는다.
     * 사용자 입력은 사전 조회 말고도 앞 글자 비교, 중복 검사에 함께 쓰이므로,
     * 입구에서 한 번만 다듬어야 모든 검사가 같은 값을 본다. 구현마다 따로 다듬으면 결과가 달라질 수 있다.
     *
     * @param name 찾을 단어 (예: "사과"). 앞뒤 공백을 지운 값을 넘긴다.
     * @return 사전에 명사로 있으면 그 항목, 없거나 명사가 아니면 빈 Optional
     */
    Optional<DictionaryEntry> findNoun(String name);

    /**
     * 주어진 글자로 시작하는 명사를 사전에서 찾는다. 봇이 낼 단어 후보를 고르는 데 쓰인다.
     * 없으면 null 이 아니라 빈 리스트를 돌려준다. 호출하는 쪽이 null 체크를 안 해도 되게 하기 위해서다.
     * <p>
     * 구현은 조건에 맞는 명사를 빠짐없이 돌려주는 것을 원칙으로 한다.
     * 일부만 돌려주면, 돌려준 단어가 모두 이미 쓰였을 때 사전에 이을 단어가 더 있는데도 봇이 지게 된다.
     * 다만 실제 사전(StdictDictionaryService)은 전부를 돌려주지 못한다. 외부 API의 시작 검색이 느려서(10개에 약 1초)
     * 조금씩만 받기 때문이다. DB에 그 글자로 시작하는 단어가 10개보다 적을 때 최대 20개를 받아 저장하고,
     * DB에 쌓인 단어(사용자가 낸 단어 포함)를 돌려준다.
     * 그래서 한 대전에서 같은 글자로 시작하는 단어를 열 개 넘게 주고받으면, 사전에 단어가 더 있어도 봇이 질 수 있다.
     *
     * @param firstChar 단어의 첫 글자. (예: '과')
     * @return 그 글자로 시작하는 명사들. 순서는 구현마다 다를 수 있다. 없으면 빈 리스트.
     */
    List<DictionaryEntry> findNounsStartingWith(char firstChar);

    /**
     * 여러 글자 중 하나로 시작하는 명사를 모두 찾는다. 두음법칙으로 이을 수 있는 글자가 둘일 때 쓴다. (예: "력"·"역")
     * 기본 구현은 글자마다 findNounsStartingWith를 차례로 부른다. 실제 사전은 글자별 검색을 동시에 해서 기다리는 시간을 줄인다.
     *
     * @param firstChars 단어의 첫 글자들. 결과는 이 순서대로 이어 붙인다.
     * @return 그 글자들로 시작하는 명사들. 없으면 빈 리스트.
     */
    default List<DictionaryEntry> findNounsStartingWithAny(List<Character> firstChars) {
        return firstChars.stream()
                .flatMap(firstChar -> findNounsStartingWith(firstChar).stream())
                .toList();
    }
}
