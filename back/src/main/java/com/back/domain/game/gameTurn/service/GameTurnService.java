package com.back.domain.game.gameTurn.service;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.service.BotWordSelector;
import com.back.domain.word.word.service.WordRuleValidator;
import com.back.domain.word.word.service.WordService;
import com.back.global.exception.ServiceException;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * 단어 제출 한 번을 처리하는 서비스: 규칙 검증 → 사용자 턴 저장 → 봇 단어 선택 → 봇 턴 저장.
 * <p>
 * GameService에 두지 않는 이유: WordRuleValidator와 BotWordSelector가 GameService를 주입받고 있어서,
 * GameService가 다시 그 둘을 주입받으면 순환 참조가 되어 스프링이 뜨지 않는다.
 */
@Service
@RequiredArgsConstructor // final 필드를 받는 생성자를 만들어 준다 (생성자 주입)
public class GameTurnService {
    private final GameService gameService;
    private final WordService wordService;
    private final WordRuleValidator wordRuleValidator;
    private final BotWordSelector botWordSelector;

    /**
     * 단어 제출 한 번의 결과.
     *
     * @param userTurn 사용자가 낸 단어의 턴
     * @param botTurn  봇이 이어서 낸 단어의 턴. 봇이 단어를 잇지 못해 대전이 끝났으면 null
     */
    public record SubmitResult(GameTurn userTurn, GameTurn botTurn) {
    }

    /**
     * 사용자의 단어를 받아 턴으로 저장하고, 봇의 응답 턴까지 저장한다.
     * 봇이 이을 단어가 없으면 대전은 사용자 승리(NO_WORD)로 끝나 있고, 결과의 botTurn이 null이다.
     * <p>
     * 호출하는 쪽은 대전 행을 잠근 뒤(GameService.findOwnedByIdForUpdate) 같은 트랜잭션에서 불러야 한다.
     * 잠그지 않으면 같은 대전에 동시에 온 두 요청이 둘 다 규칙 검증을 통과할 수 있다.
     *
     * @param game    단어를 낼 대전
     * @param rawName 사용자가 입력한 단어. 앞뒤 공백은 여기서 지운다.
     * @return 저장한 사용자 턴과 봇 턴
     * @throws ServiceException 규칙에 어긋나면 400-2 ~ 400-6
     */
    @Transactional
    public SubmitResult submit(Game game, String rawName) {
        // 입력은 여기서 한 번만 다듬는다. 앞 글자 비교, 중복 검사, 사전 조회가 모두 같은 값을 보게 하기 위해서다.
        // null은 그대로 넘겨서 규칙 검증이 400-4로 거절하게 둔다.
        String name = rawName == null ? null : rawName.strip();

        DictionaryEntry userEntry = wordRuleValidator.validate(game, name);

        // 사용자 턴을 먼저 저장해야 한다. 봇은 "마지막 턴"과 "이미 쓴 단어"를 DB에서 읽어 단어를 고른다.
        GameTurn userTurn = addTurn(game, userEntry, PlayerType.USER);

        // 빈 Optional이면 BotWordSelector가 이미 대전을 끝낸 상태라서 여기서 finish를 다시 부르지 않는다.
        GameTurn botTurn = botWordSelector.selectOrFinish(game)
                .map(botEntry -> addTurn(game, botEntry, PlayerType.BOT))
                .orElse(null);

        return new SubmitResult(userTurn, botTurn);
    }

    /**
     * 사전 항목을 Word로 바꿔(없으면 저장) 그 단어로 턴을 쌓는다.
     */
    private GameTurn addTurn(Game game, DictionaryEntry entry, PlayerType playerType) {
        Word word = wordService.findOrCreate(entry);

        try {
            return gameService.addTurn(game, word, playerType);
        } catch (DataIntegrityViolationException e) {
            // 규칙 검증은 글자(name)로 중복을 보지만, DB는 (game_id, word_id) 유니크 제약으로 한 번 더 막는다.
            // 검증을 통과했는데 제약에 걸리면 500 대신 같은 사유(400-3)로 알려 준다. 그 밖의 무결성 오류는 그대로 올린다.
            // 이 시점에 트랜잭션은 이미 롤백 전용이라, 예외를 삼키고 계속 진행하면 안 된다.
            //
            // 사용자 턴일 때만 바꾼다. 봇 턴이 제약에 걸린 것은 봇이 쓴 단어를 고른 서버 쪽 버그인데,
            // 400-3으로 바꾸면 사용자의 단어는 정상이었는데도 "이미 사용한 단어"라고 잘못 알려 주게 된다.
            if (playerType == PlayerType.USER && isGameWordUniqueViolation(e)) {
                throw new ServiceException("400-3", "이번 대전에서 이미 사용한 단어입니다.");
            }

            throw e;
        }
    }

    /**
     * 예외 원인 중에 (game_id, word_id) 유니크 제약 위반이 있는지 확인한다.
     * DB마다 제약 이름의 대소문자가 달라서 소문자로 바꿔 비교한다.
     */
    private static boolean isGameWordUniqueViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConstraintViolationException cve
                    && cve.getConstraintName() != null
                    && cve.getConstraintName().toLowerCase(Locale.ROOT).contains(GameTurn.UK_GAME_WORD)) {
                return true;
            }
        }

        return false;
    }
}
