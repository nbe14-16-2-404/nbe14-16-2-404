package com.back.domain.game.gameTurn.service;

import com.back.domain.game.game.dto.GameDto;
import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.dto.GameTurnDto;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.domain.game.gameTurn.entity.PlayerType;
import com.back.domain.member.member.entity.Member;
import com.back.domain.word.word.dto.DictionaryEntry;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.service.BotWordSelector;
import com.back.domain.word.word.service.WordRuleValidator;
import com.back.domain.word.word.service.WordService;
import com.back.global.exception.ServiceException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Locale;

/**
 * 단어 제출 한 번을 처리하는 서비스: 규칙 검증 → 사전 조회 → 사용자 턴 저장 → 봇 단어 선택 → 봇 턴 저장.
 * <p>
 * GameService에 두지 않는 이유: WordRuleValidator와 BotWordSelector가 GameService를 주입받고 있어서,
 * GameService가 다시 그 둘을 주입받으면 순환 참조가 되어 스프링이 뜨지 않는다.
 */
@Service
public class GameTurnService {
    private final GameService gameService;
    private final WordService wordService;
    private final WordRuleValidator wordRuleValidator;
    private final BotWordSelector botWordSelector;
    // 단어 제출을 세 단계로 나눠 단계마다 트랜잭션을 따로 연다. @Transactional 대신 TransactionTemplate을 쓰는 이유:
    // 한 메서드 안에서 "트랜잭션 → 트랜잭션 없음 → 트랜잭션"을 차례로 해야 하는데,
    // @Transactional은 메서드 전체에 걸리고 같은 클래스 안의 호출에는 적용되지 않는다.
    private final TransactionTemplate readOnlyTransaction;
    private final TransactionTemplate writeTransaction;

    /**
     * final 필드에서 만들 수 없는 TransactionTemplate 두 개를 만들기 위해 생성자를 직접 쓴다.
     */
    public GameTurnService(
            GameService gameService,
            WordService wordService,
            WordRuleValidator wordRuleValidator,
            BotWordSelector botWordSelector,
            PlatformTransactionManager transactionManager
    ) {
        this.gameService = gameService;
        this.wordService = wordService;
        this.wordRuleValidator = wordRuleValidator;
        this.botWordSelector = botWordSelector;

        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
        this.writeTransaction = new TransactionTemplate(transactionManager);
    }

    /**
     * 단어 제출 한 번의 결과. 응답에 그대로 쓸 수 있게 DTO로 담는다.
     * <p>
     * 엔티티가 아니라 DTO를 돌려주는 이유: 턴의 단어(GameTurn.word)는 지연 로딩이라, 트랜잭션이 끝난 뒤에 꺼내면
     * 읽을 수 없다. 그래서 트랜잭션 안에서 DTO로 바꿔 둔다.
     *
     * @param userTurn 사용자가 낸 단어의 턴
     * @param botTurn  봇이 이어서 낸 단어의 턴. 봇이 단어를 잇지 못해 대전이 끝났으면 null
     * @param game     턴을 저장한 뒤의 대전 상태 (지금까지의 턴과 다음 글자 포함)
     */
    public record SubmitResult(GameTurnDto userTurn, GameTurnDto botTurn, GameDto game) {
    }

    /**
     * 사용자의 단어를 받아 턴으로 저장하고, 봇의 응답 턴까지 저장한다.
     * 봇이 이을 단어가 없으면 대전은 사용자 승리(NO_WORD)로 끝나 있고, 결과의 botTurn이 null이다.
     * <p>
     * 세 단계로 처리한다. 사전 조회(외부 HTTP)를 트랜잭션 밖에서 하기 위해서다.
     * 트랜잭션 안에서 사전을 부르면 응답을 기다리는 동안 DB 연결과 대전 행 잠금을 붙잡는다.
     * 운영 DB 연결은 5개라서, 사전이 느린 요청이 몇 개만 겹쳐도 로그인·조회 같은 다른 API까지 연결을 기다리게 된다. (WORD-59)
     * <ol>
     *     <li>읽기 트랜잭션: 주인 확인(403-2, 404-1), 제한 시간 검사(400-7), 사전 없이 하는 규칙 검사. 잠그지 않는다.
     *     주인이 아닌 요청이나 규칙에 어긋난 단어로 사전 호출 한도를 쓰지 않게 사전보다 먼저 한다.</li>
     *     <li>트랜잭션 없음: 사용자 단어의 사전 조회(400-5)와 봇 후보 받기. DB 연결을 붙잡지 않는다.</li>
     *     <li>쓰기 트랜잭션: 대전 행을 잠그고 규칙을 다시 검사한 뒤 사용자 턴·봇 턴을 저장한다.
     *     1단계 뒤에 같은 대전의 다른 요청(단어 제출, 기권)이 먼저 끝났을 수 있어서 잠근 뒤 한 번 더 검사한다.</li>
     * </ol>
     * 이 메서드에는 트랜잭션이 없어야 한다. 호출하는 쪽이 트랜잭션을 열고 부르면 세 단계가 그 안에 묶여 나눈 의미가 없어진다.
     *
     * @param gameId     단어를 낼 대전 번호
     * @param actor      로그인한 회원. 게스트면 null
     * @param guestToken 게스트 쿠키 값. 없으면 null
     * @param rawName    사용자가 입력한 단어. 앞뒤 공백은 여기서 지운다.
     * @return 저장한 사용자 턴, 봇 턴, 대전 상태
     * @throws ServiceException 404-1, 403-2, 규칙에 어긋나면 400-2 ~ 400-6, 제한 시간이 지났으면 400-7, 사전 장애면 503-1
     */
    public SubmitResult submit(long gameId, Member actor, String guestToken, String rawName) {
        // 입력은 여기서 한 번만 다듬는다. 앞 글자 비교, 중복 검사, 사전 조회가 모두 같은 값을 보게 하기 위해서다.
        // null은 그대로 넘겨서 규칙 검사가 400-4로 거절하게 둔다.
        String name = rawName == null ? null : rawName.strip();

        // 1단계: 주인 확인, 제한 시간 검사, 사전 없이 하는 규칙 검사
        readOnlyTransaction.executeWithoutResult(status -> {
            Game game = gameService.findOwnedById(gameId, actor, guestToken);
            // 제한 시간(+여유 시간)이 지난 뒤 낸 단어는 받지 않는다(400-7). 화면은 400-7을 받으면 timeout API로 대전을 끝낸다.
            // 3단계에서 다시 재지 않는다. 사전 응답을 기다린 시간까지 사용자 시간으로 치면, 제때 낸 단어가 거절될 수 있다.
            // 그사이 timeout API가 대전을 끝냈다면 3단계의 규칙 재검사가 400-6으로 막는다.
            gameService.checkSubmitTime(game);
            wordRuleValidator.checkRules(game, name);
        });

        // 2단계: 사전 조회 (트랜잭션 밖)
        DictionaryEntry userEntry = wordRuleValidator.findNoun(name);
        // 봇은 사용자 단어의 끝 글자로 이어야 하므로, 턴을 저장하기 전에 후보를 미리 받아 둔다.
        List<DictionaryEntry> botCandidates = botWordSelector.fetchCandidates(lastCharOf(userEntry.name()));

        // 3단계: 잠그고 다시 검사한 뒤 저장
        return writeTransaction.execute(status -> {
            // 대전 행을 잠근다. 같은 대전에 단어 제출·기권이 동시에 와도 여기서부터는 차례로 처리된다.
            Game game = gameService.findOwnedByIdForUpdate(gameId, actor, guestToken);
            wordRuleValidator.checkRules(game, name);

            // 사용자 턴을 먼저 저장해야 한다. 봇은 "마지막 턴"과 "이미 쓴 단어"를 DB에서 읽어 단어를 고른다.
            GameTurn userTurn = addTurn(game, userEntry, PlayerType.USER);

            // 빈 Optional이면 BotWordSelector가 이미 대전을 끝낸 상태라서 여기서 finish를 다시 부르지 않는다.
            GameTurn botTurn = botWordSelector.selectOrFinish(game, botCandidates)
                    .map(botEntry -> addTurn(game, botEntry, PlayerType.BOT))
                    .orElse(null);

            return new SubmitResult(
                    new GameTurnDto(userTurn),
                    botTurn == null ? null : new GameTurnDto(botTurn),
                    // 턴 목록을 넘겨야 game.nextChar(다음 글자)와 game.turns가 채워진다.
                    // 방금 저장한 사용자 턴·봇 턴까지 들어간다. (같은 트랜잭션이라 조회 전에 저장 내용이 DB에 반영된다)
                    new GameDto(game, gameService.findTurns(game))
            );
        });
    }

    /**
     * 단어의 끝 글자. Word.lastChar와 같은 방식으로 계산한다.
     */
    private static char lastCharOf(String name) {
        return name.charAt(name.length() - 1);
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
