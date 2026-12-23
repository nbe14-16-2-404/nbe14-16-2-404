package com.back.domain.word.word.service;

import com.back.domain.word.word.dto.DictionaryEntry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 하드코딩한 단어로 동작하는 가짜 사전.
 * 실제 사전 API 없이도 규칙 검증, 봇, 단어 제출을 개발하고 테스트할 수 있게 한다.
 * <p>
 * 스프링 빈 애너테이션(@Service)을 붙이지 않는다. 어떤 구현을 쓸지는 DictionaryConfig가 고른다.
 */
public class FakeDictionaryService implements DictionaryService {
    // 여러 턴을 주고받는 테스트를 쓸 수 있게, 끝 글자와 첫 글자가 이어지는 단어를 사슬 세 개로 골랐다.
    // 1) 사과 → 과자 → 자전거 → 거미 → 미소 → 소나무 → 무지개 → 개나리 → 리본 → 본보기 → 기차 → 차표 → 표지 → 지구 → 구름
    //    "구름"에서 끝난다. "름"으로 시작하는 단어를 일부러 두지 않아, 이을 단어가 없는 상황을 테스트할 수 있다.
    // 2) 나무 → 무대 → 대문 → 문제 → 제자 → 자리 (자리 → 리본으로 1번 사슬에 합류한다)
    // 3) 가방 → 방학 → 학교 → 교실 → 실수 → 수박 → 박수 (박수 → 수박으로 되돌아간다)
    // "이름"은 두음법칙 테스트용이다. "개나리", "자리"의 "리" 뒤에 "이"로 시작하는 단어로 이을 수 있다.
    // 끝 글자가 "름"이라 "구름"처럼 막다른 단어다.
    private static final String[][] NOUNS = {
            {"사과", "사과나무의 열매."},
            {"과자", "밀가루나 쌀가루 등에 설탕, 우유 따위를 섞어 굽거나 튀긴 음식."},
            {"자전거", "사람이 타고 앉아 두 다리의 힘으로 바퀴를 돌려서 가게 된 탈것."},
            {"거미", "거미목의 동물을 통틀어 이르는 말."},
            {"미소", "소리 없이 빙긋이 웃음."},
            {"소나무", "소나뭇과의 늘푸른큰키나무."},
            {"무지개", "공중의 물방울에 햇빛이 굴절되어 나타나는 일곱 빛깔의 줄."},
            {"개나리", "물푸레나뭇과의 낙엽 활엽 관목."},
            {"리본", "끈이나 띠 모양의 장식용 헝겊."},
            {"본보기", "본을 받을 만한 대상."},
            {"기차", "기관차에 여객차나 화물차를 연결하여 궤도 위를 운행하는 차량."},
            {"차표", "차를 타기 위하여 돈을 주고 사는 표."},
            {"표지", "책의 맨 앞뒤의 겉장."},
            {"지구", "태양에서 셋째로 가까운 행성."},
            {"구름", "공기 중의 수분이 엉겨서 미세한 물방울이나 얼음 결정으로 떠 있는 것."},
            {"나무", "줄기나 가지가 목질로 된 여러해살이 식물."},
            {"무대", "노래, 춤, 연극 따위를 하기 위하여 마련한 자리."},
            {"대문", "큰 문. 주로 집의 정문을 이른다."},
            {"문제", "해답을 요구하는 물음."},
            {"제자", "스승으로부터 가르침을 받는 사람."},
            {"자리", "사람이나 물체가 차지하고 있는 공간."},
            {"가방", "물건을 넣어 들거나 메고 다닐 수 있게 만든 용구."},
            {"방학", "학교에서 학기를 마치고 일정 기간 수업을 쉬는 일."},
            {"학교", "학생에게 교육을 실시하는 기관."},
            {"교실", "학교에서 수업에 쓰는 방."},
            {"실수", "조심하지 아니하여 잘못함."},
            {"수박", "박과의 한해살이 덩굴풀. 또는 그 열매."},
            {"박수", "기쁨, 찬성, 환영을 나타내려고 두 손뼉을 마주 침."},
            {"이름", "다른 것과 구별하기 위하여 사물, 단체, 현상 따위에 붙여서 부르는 말."},
    };

    // 단어 → 사전 항목. 넣은 순서를 지키려고 LinkedHashMap을 쓴다 (코드 번호가 위 목록 순서와 같아진다).
    private final Map<String, DictionaryEntry> entries = new LinkedHashMap<>();

    /**
     * 하드코딩한 명사 목록으로 가짜 사전을 만든다.
     */
    public FakeDictionaryService() {
        for (int i = 0; i < NOUNS.length; i++) {
            String name = NOUNS[i][0];
            // 실제 사전 번호(숫자)와 겹치지 않게 FAKE- 접두어를 붙인다.
            // 범주를 "일반어"로 넣어야 쉬운 단어(isEasy)로 친다. 비워 두면 사전 키가 없는 환경에서 쉬움 봇이 첫 차례에 진다. (WORD-131)
            entries.put(name, new DictionaryEntry("FAKE-" + (i + 1), name, NOUNS[i][1], "명사", "일반어", ""));
        }
    }

    /**
     * 목록에 있는 단어만 찾아 준다.
     * 목록에는 명사만 있으므로, 명사가 아닌 단어(예: "먹다")는 자연히 빈 Optional이 된다.
     */
    @Override
    public Optional<DictionaryEntry> findNoun(String name) {
        // Map.get(null)은 예외 없이 null을 주지만, 의도를 드러내려고 따로 막는다.
        if (name == null) {
            return Optional.empty();
        }

        return Optional.ofNullable(entries.get(name));
    }

    /**
     * 목록에서 첫 글자가 같은 단어를 모두 고른다.
     * 단어 수가 적어서 전체를 훑어도 충분하다. (실제 사전 구현은 WORD-41에서 API 호출로 구현한다)
     */
    @Override
    public List<DictionaryEntry> findNounsStartingWith(char firstChar) {
        return entries.values().stream()
                .filter(entry -> entry.name().charAt(0) == firstChar)
                .toList();
    }
}
