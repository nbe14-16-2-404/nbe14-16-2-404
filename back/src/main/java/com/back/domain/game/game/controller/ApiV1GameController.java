package com.back.domain.game.game.controller;

import com.back.domain.game.game.dto.GameDto;
import com.back.domain.game.game.entity.Game;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/games")
@RequiredArgsConstructor
@Tag(name = "ApiV1GameController", description = "API 대전 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameController {
    private final GameService gameService;
    private final Rq rq;

    @PostMapping
    @Transactional
    @Operation(summary = "대전 시작 (회원·게스트)")
    public RsData<GameDto> start() {
        Member actor = rq.getActorFromDb();

        Game game;

        if (actor != null) {
            game = gameService.startForMember(actor);
        } else {
            // 이전 대전의 쿠키를 덮어쓰기 전에 읽어 두어야, 그 대전을 기권패로 정리할 수 있다.
            String previousGuestToken = rq.getCookieValue("guestToken", null);
            String guestToken = UUID.randomUUID().toString();
            rq.setCookie("guestToken", guestToken);
            game = gameService.startForGuest(guestToken, previousGuestToken);
        }

        return new RsData<>(
                "201-1",
                "대전이 시작되었습니다.",
                new GameDto(game)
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

        return new GameDto(game);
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
                new GameDto(game)
        );
    }
}
