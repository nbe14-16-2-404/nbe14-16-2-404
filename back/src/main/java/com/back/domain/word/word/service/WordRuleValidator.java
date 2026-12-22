package com.back.domain.word.word.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.global.exception.ServiceException;
import com.back.standard.util.DueumRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 제출한 단어가 끝말잇기 규칙에 맞는지 검증하는 클래스. 저장은 하지 않는다.
 * <p>
 * 검사를 둘로 나눈다: DB만 보는 규칙 검사(checkRules)와 사전 조회(findNoun).
 * 사전 조회는 외부 HTTP 호출이라 트랜잭션 밖에서 불러야 한다. 트랜잭션 안에서 부르면 사전 응답을 기다리는 동안
 * DB 연결과 대전 행 잠금을 붙잡아, 사전이 느릴 때 다른 API까지 연결을 못 얻고 기다리게 된다. (WORD-59)
 */
@Service
@RequiredArgsConstructor // final 필드를 받는 생성자를 만들어 준다 (생성자 주입)
public class WordRuleValidator {
    // 끝말잇기에서 낼 수 있는 가장 짧은 단어의 글자 수
    // 봇(BotWordSelector) 도 같은 기준을 쓰므로 상수로 두고 공유한다. (중복 정의하지 않는다)
    static final int MIN_LENGTH = 2;

    private final DictionaryService dictionaryService;
    private final GameService gameService;

    /**
     * 사전을 보지 않고 할 수 있는 규칙을 순서대로 검사한다: 400-6 → 400-4 → 400-5(한글 아님) → 400-2 → 400-3.
     * 사전 조회(findNoun)보다 먼저 부른다. 여기서 걸러질 입력으로 사전 API의 하루 호출 한도를 쓰지 않기 위해서다.
     * <p>
     * 이 메서드는 검사만 한다. 검사와 저장 사이에 다른 요청이 끼어들면 둘 다 통과할 수 있으므로,
     * 저장하기 직전에 대전 행을 잠그고(findOwnedByIdForUpdate) 같은 트랜잭션에서 한 번 더 불러야 한다.
     *
     * @param game 단어를 낼 대전
     * @param name 사용자가 낸 단어. 앞뒤 공백을 지운 값을 넘긴다.
     * @throws ServiceException 규칙에 어긋나면 400-2 ~ 400-6
     */
    // 마지막 턴에서 단어를 꺼낼 때(lastTurn.getWord()) 지연 로딩이 일어나므로 트랜잭션이 필요하다.
    // 읽기만 하므로 readOnly로 둔다. 호출하는 쪽에 이미 트랜잭션이 있으면 거기에 참여한다.
    @Transactional(readOnly = true)
    public void checkRules(Game game, String name) {
        // 400-6: 메모리에 있는 값만 보는 가장 싼 검사라서 맨 앞에 둔다.
        if (game.isFinished()) {
            throw new ServiceException("400-6", "이미 종료된 대전입니다.");
        }

        // 400-4: null도 여기서 함께 막아 아래 검사들이 null을 신경 쓰지 않게 한다.
        if (name == null || name.length() < MIN_LENGTH) {
            throw new ServiceException("400-4", "단어는 %d글자 이상이어야 합니다.".formatted(MIN_LENGTH));
        }

        // 400-5: 한글 음절이 아닌 글자(공백, 영문, 숫자, 자음·모음만 있는 글자)가 있으면 사전에 있을 수 없다.
        // 사전 API를 부르지 않고 여기서 바로 거절한다. 호출하는 쪽이 공백 제거를 잊은 입력도 여기서 걸린다.
        // 앞 글자 검사보다 먼저 둔다. " 과자"가 앞 글자 불일치(400-2)로 잘못 안내되지 않게 하기 위해서다.
        if (!isHangulSyllables(name)) {
            throw new ServiceException("400-5", "한글 단어만 입력할 수 있습니다.");
        }

        // 400-2: 첫 턴에는 이전 단어가 없으므로 검사하지 않는다.
        Optional<GameTurn> lastTurn = gameService.findLastTurn(game);

        if (lastTurn.isPresent()) {
            char lastChar = lastTurn.get().getWord().getLastChar().charAt(0);

            // 글자를 직접 비교하지 않고 두음법칙을 거친다. (예: "력"으로 끝나면 "역"으로 시작해도 된다)
            if (!DueumRule.canFollow(lastChar, name.charAt(0))) {
                // 두음법칙으로 허용되는 글자도 함께 알려 준다. (예: '력' 또는 '역') 원래 글자만 알려 주면 이을 단어가 없다고 오해한다.
                throw new ServiceException("400-2", "%s(으)로 시작하는 단어를 입력해 주세요.".formatted(formatAllowedChars(lastChar)));
            }
        }

        // 400-3: 단어 글자(name)로 비교한다.
        // Word 엔티티로 비교하면 글자가 같은 다른 뜻의 단어(동음이의어)는 다른 행이라 같은 글자를 두 번 낼 수 있다.
        if (gameService.isWordNameUsed(game, name)) {
            throw new ServiceException("400-3", "이번 대전에서 이미 사용한 단어입니다.");
        }
    }

    /**
     * 단어가 사전에 명사로 있는지 확인한다. 규칙 검사(checkRules)를 통과한 뒤에 부른다.
     * <p>
     * 트랜잭션 밖에서 불러야 한다. 사전 조회는 외부 HTTP 호출이라, 트랜잭션 안에서 부르면 응답을 기다리는 동안 DB 연결을 붙잡는다.
     * 그래서 @Transactional을 붙이지 않는다.
     *
     * @param name 사용자가 낸 단어. 앞뒤 공백을 지운 값을 넘긴다.
     * @return 사전에서 찾은 항목. 호출하는 쪽이 이걸로 Word를 저장한다.
     * @throws ServiceException 사전에 없거나 명사가 아니면 400-5, 사전 서버 장애면 503-1
     */
    public DictionaryEntry findNoun(String name) {
        // 400-5: 사전에 없는 단어와 명사가 아닌 단어는 둘 다 빈 Optional로 온다.
        return dictionaryService.findNoun(name)
                .orElseThrow(() -> new ServiceException("400-5", "사전에 없는 단어이거나 명사가 아닙니다."));
    }

    /**
     * 모든 글자가 완성된 한글 음절(가~힣)인지 확인한다.
     * 봇(BotWordSelector)도 같은 기준으로 후보를 거르므로 패키지 안에 공개한다.
     * 필드를 쓰지 않는 계산이라 static으로 둔다.
     */
    static boolean isHangulSyllables(String name) {
        return name.chars().allMatch(c -> c >= '가' && c <= '힣');
    }

    /**
     * 끝 글자 뒤에 이을 수 있는 글자를 400-2 메시지용 문구로 만든다.
     * 예: '력' → "'력' 또는 '역'", '교' → "'교'"
     */
    static String formatAllowedChars(char lastChar) {
        return DueumRule.allowedFirstChars(lastChar).stream()
                .map(c -> "'" + c + "'")
                .collect(Collectors.joining(" 또는 "));
    }
}
