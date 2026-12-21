package com.back.domain.game.gameTurn.controller;

import com.back.domain.game.game.dto.GameDto;
import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.service.GameService;
import com.back.domain.game.gameTurn.dto.GameTurnDto;
import com.back.domain.game.gameTurn.service.GameTurnService;
import com.back.global.exception.ServiceException;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 대전의 턴(단어 제출) API.
 * 주소는 대전 아래(/games/{gameId}/turns)에 있지만, 턴을 다루므로 대전 컨트롤러와 나눠 둔다.
 */
@RestController
@RequestMapping("/api/v1/games/{gameId}/turns")
@RequiredArgsConstructor
@Tag(name = "ApiV1GameTurnController", description = "API 대전 턴 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameTurnController {
    private final GameService gameService;
    private final GameTurnService gameTurnService;
    private final Rq rq;

    /**
     * 단어 제출 요청 본문.
     *
     * @param name 사용자가 낸 단어. 앞뒤 공백은 서버가 지운다.
     */
    public record GameTurnCreateReqBody(
            // 비어 있는 입력은 규칙 검증까지 보내지 않고 요청 형식 오류(400-1)로 거절한다.
            @NotBlank
            String name
    ) {
    }

    /**
     * 단어 제출 응답 본문. 노션 명세의 GameTurnCreateResBody 기준.
     *
     * @param userTurn 사용자가 낸 단어의 턴
     * @param botTurn  봇이 이어서 낸 단어의 턴. 봇이 단어를 잇지 못하면 null
     * @param game     제출 뒤의 대전 상태. 봇이 단어를 잇지 못하면 FINISHED / WIN / NO_WORD
     */
    public record GameTurnCreateResBody(
            GameTurnDto userTurn,
            GameTurnDto botTurn,
            GameDto game
    ) {
    }

    /**
     * 단어를 제출한다. 규칙에 맞으면 사용자 턴을 저장하고, 봇의 응답 턴까지 한 번에 돌려준다.
     */
    @PostMapping
    // 주인 확인, 규칙 검증, 턴 저장, 봇 응답을 한 트랜잭션으로 묶는다. 중간에 실패하면 사용자 턴도 저장되지 않는다.
    @Transactional
    @Operation(
            summary = "단어 제출 (대전 주인만)",
            description = "규칙 위반은 400-2(앞 글자), 400-3(중복), 400-4(글자 수), 400-5(사전에 없음), 400-6(종료된 대전), 400-7(제한 시간 지남)"
    )
    public RsData<GameTurnCreateResBody> create(
            @PathVariable long gameId,
            @Valid @RequestBody GameTurnCreateReqBody reqBody
    ) {
        // 대전 행을 잠근다. 같은 대전에 단어 제출·기권이 동시에 와도 차례로 처리된다.
        Game game = gameService.findOwnedByIdForUpdate(
                gameId,
                rq.getActor(),
                rq.getCookieValue("guestToken", null)
        );

        // 제한 시간(+여유 시간)이 지난 뒤 낸 단어는 받지 않는다(400-7). 화면은 400-7을 받으면 timeout API로 대전을 끝낸다.
        gameService.checkSubmitTime(game);

        GameTurnService.SubmitResult result;

        try {
            result = gameTurnService.submit(game, reqBody.name());
        } catch (RuntimeException e) {
            // 사전 서버 장애(503-1) 같은 외부 장애로 제출이 취소되면, 사용자 잘못이 아니므로 이번 턴 시간을 새로 준다.
            // 규칙 위반(4xx)은 그대로 둔다. 틀린 단어를 계속 내서 시간을 늘리지 못하게 하기 위함이다.
            if (isServiceUnavailable(e)) {
                gameService.restartTurnAfterRollback(game.getId());
            }

            throw e;
        }

        return new RsData<>(
                "201-1",
                "단어를 제출했습니다.",
                new GameTurnCreateResBody(
                        new GameTurnDto(result.userTurn()),
                        // 봇이 단어를 잇지 못했으면 botTurn이 null이다. 이때 game은 이미 끝난 상태로 나간다.
                        result.botTurn() == null ? null : new GameTurnDto(result.botTurn()),
                        // 턴 목록을 넘겨야 game.nextChar(다음 글자)와 game.turns가 채워진다.
                        // 대전 화면은 다음 글자를 서버가 준 nextChar로 그리므로, 턴 없이 만들면 안내가 비어 보인다.
                        // 방금 저장한 사용자 턴·봇 턴까지 들어간다. (같은 트랜잭션이라 조회 전에 저장 내용이 DB에 반영된다)
                        new GameDto(game, gameService.findTurns(game))
                )
        );
    }

    // 외부 장애(503)로 제출이 취소됐는지. 이때만 시간을 새로 준다.
    // 500(처리하지 못한 예외)까지 넣지 않는 이유: 특정 입력에서 500이 나는 버그가 있으면,
    // 그 입력을 계속 내서 제한 시간을 끝없이 늘릴 수 있기 때문이다.
    private static boolean isServiceUnavailable(RuntimeException e) {
        return e instanceof ServiceException se && se.getRsData().statusCode() == 503;
    }
}
