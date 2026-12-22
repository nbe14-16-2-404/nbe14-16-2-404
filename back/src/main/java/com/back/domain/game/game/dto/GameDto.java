package com.back.domain.game.game.dto;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameDifficulty;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.entity.GameStatus;
import com.back.domain.game.gameTurn.dto.GameTurnDto;
import com.back.domain.game.gameTurn.entity.GameTurn;
import com.back.standard.util.DueumRule;

import java.time.LocalDateTime;
import java.util.List;

// Notion 명세의 GameDto 기준 (nextChar, turns 포함)
public class GameDto {
    public final long id;
    public final GameStatus status;
    public final GameResult result;
    public final GameEndReason endReason;
    public final boolean guest;
    // 봇 난이도. 난이도가 생기기 전의 대전은 HARD
    public final GameDifficulty difficulty;
    // 다음에 이어야 할 글자. 첫 턴이면 null
    // 마지막 단어의 끝 글자를 그대로 담는다. 두음법칙으로 바뀐 글자까지 담은 목록은 아래 nextChars다.
    public final String nextChar;
    // 다음 단어가 시작할 수 있는 글자들. 원래 글자(nextChar)가 항상 첫 번째, 두음법칙으로 바뀐 글자가 있으면 그 뒤에 온다. 첫 턴이면 빈 목록
    // 예: "노력" 다음이면 ["력", "역"], "학교" 다음이면 ["교"]
    // 화면이 두음법칙을 따로 계산하지 않고, 규칙 검증(WordRuleValidator)과 같은 DueumRule 결과를 그대로 보여 주게 하려고 서버가 내려준다.
    // nextChar는 이미 쓰는 화면이 있어 지우지 않고 남긴다.
    public final List<String> nextChars;
    // 지금까지의 턴 (turnNumber 오름차순)
    // 새로고침해도 대전 화면이 이전 턴을 다시 그리고, 결과 화면이 "이번 판 단어"를 보여 주려면 응답에 턴이 있어야 한다.
    public final List<GameTurnDto> turns;
    // 이번 사용자 턴의 남은 시간(밀리초). 시간이 지났으면 0, 끝난 대전이면 null
    // 화면은 이 값으로 마감 시각을 잡아 타이머를 그리고, 0이 되면 timeout API를 부른다.
    public final Long remainingMillis;
    public final LocalDateTime createdAt;
    public final LocalDateTime endedAt;

    // 대전 하나를 돌려주는 API(대전 시작·조회·기권)용: 턴과 다음 글자까지 채운다.
    // turns는 turnNumber 오름차순으로 넘겨야 한다 (GameService.findTurns가 그 순서로 준다).
    public GameDto(Game game, List<GameTurn> turns) {
        this.id = game.getId();
        this.status = game.getStatus();
        this.result = game.getResult();
        this.endReason = game.getEndReason();
        this.guest = game.isGuest();
        this.difficulty = game.getDifficulty();
        this.turns = turns.stream()
                .map(GameTurnDto::new)
                .toList();
        this.nextChar = turns.isEmpty()
                ? null
                : turns.getLast().getWord().getLastChar();
        this.nextChars = nextChar == null
                ? List.of()
                : DueumRule.allowedFirstChars(nextChar.charAt(0)).stream()
                .map(String::valueOf)
                .toList();
        this.remainingMillis = game.getRemainingMillis(LocalDateTime.now());
        this.createdAt = game.getCreatedAt();
        this.endedAt = game.getEndedAt();
    }

    // 대전 목록 API(내 기록의 대전 목록 등)용: 턴을 채우지 않는다. turns·nextChars는 빈 목록, nextChar는 null
    // 목록의 대전마다 턴을 조회하면 대전 수만큼 쿼리가 더 나가므로(N+1), 목록에서는 턴을 담지 않는다.
    // 턴이 필요하면 GET /api/v1/games/{id}로 대전 하나를 조회한다.
    public GameDto(Game game) {
        this(game, List.of());
    }
}
