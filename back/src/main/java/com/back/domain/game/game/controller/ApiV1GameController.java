package com.back.domain.game.game.controller;

import com.back.domain.game.game.dto.GameDto;
import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameDifficulty;
import com.back.domain.game.game.service.GameService;
import com.back.domain.member.member.entity.Member;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/games")
@RequiredArgsConstructor
@Tag(name = "ApiV1GameController", description = "API 대전 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameController {
    private final GameService gameService;
    private final Rq rq;

    /**
     * @param difficulty 봇 난이도. 보내지 않으면 어려움(HARD)
     */
    record GameStartReqBody(GameDifficulty difficulty) {
    }

    @PostMapping
    @Transactional
    @Operation(summary = "대전 시작 (회원·게스트)", description = "본문은 생략할 수 있다. 난이도를 보내지 않으면 어려움(HARD)으로 시작한다.")
    public RsData<GameDto> start(
            // 난이도가 생기기 전의 요청(본문 없음)도 그대로 받도록 본문을 필수로 두지 않는다.
            @RequestBody(required = false) GameStartReqBody reqBody
    ) {
        GameDifficulty difficulty = reqBody == null || reqBody.difficulty() == null
                ? GameDifficulty.HARD
                : reqBody.difficulty();

        Member actor = rq.getActorFromDb();

        Game game;

        if (actor != null) {
            game = gameService.startForMember(actor, difficulty);
        } else {
            // 이전 대전의 쿠키를 덮어쓰기 전에 읽어 두어야, 그 대전을 기권패로 정리할 수 있다.
            String previousGuestToken = rq.getCookieValue("guestToken", null);
            String guestToken = UUID.randomUUID().toString();
            rq.setCookie("guestToken", guestToken);
            game = gameService.startForGuest(guestToken, previousGuestToken, difficulty);
        }

        // 방금 만든 대전이라 턴이 없으므로 턴을 조회하지 않고 빈 목록을 넘긴다.
        return new RsData<>(
                "201-1",
                "대전이 시작되었습니다.",
                new GameDto(game, List.of())
        );
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    @Operation(summary = "대전 조회 (대전 주인만)")
    public GameDto getItem(@PathVariable long id) {
        Game game = gameService.findOwnedById(
                id,
                rq.getActor(),
                rq.getCookieValue("guestToken", null)
        );

        // 새로고침해도 대전 화면이 이전 턴을 다시 그릴 수 있도록, 지금까지의 턴을 함께 돌려준다.
        return new GameDto(game, gameService.findTurns(game));
    }

    @PostMapping("/{id}/surrender")
    @Transactional
    @Operation(summary = "기권 (대전 주인만)")
    public RsData<GameDto> surrender(@PathVariable long id) {
        Game game = gameService.findOwnedByIdForUpdate(
                id,
                rq.getActor(),
                rq.getCookieValue("guestToken", null)
        );

        gameService.surrender(game);

        return new RsData<>(
                "200-1",
                "기권했습니다.",
                // 기권 후 결과 화면에서 이번 판 단어를 보여 줄 수 있도록 턴을 함께 돌려준다.
                new GameDto(game, gameService.findTurns(game))
        );
    }

    // 화면의 타이머가 0이 되면 부른다. 서버 시각으로 제한 시간이 정말 지났으면 사용자 패배(TIMEOUT)로 끝낸다.
    // 아직 시간이 남았으면(화면 타이머가 빨랐던 경우) 대전을 그대로 두고, 남은 시간이 담긴 대전을 돌려줘 화면이 타이머를 다시 맞추게 한다.
    @PostMapping("/{id}/timeout")
    @Transactional
    @Operation(summary = "시간 초과 (대전 주인만)", description = "제한 시간이 지났으면 패배로 끝낸다. 아직 남았으면 대전을 그대로 돌려준다. 끝난 대전이면 400-6")
    public RsData<GameDto> timeout(@PathVariable long id) {
        // 대전 행을 잠근다. 마감 직전의 단어 제출과 동시에 와도 차례로 처리되어 둘 중 하나만 반영된다.
        Game game = gameService.findOwnedByIdForUpdate(
                id,
                rq.getActor(),
                rq.getCookieValue("guestToken", null)
        );

        boolean finished = gameService.timeout(game);

        return new RsData<>(
                "200-1",
                finished ? "제한 시간이 지나 패배했습니다." : "아직 제한 시간이 남았습니다.",
                new GameDto(game, gameService.findTurns(game))
        );
    }
}
