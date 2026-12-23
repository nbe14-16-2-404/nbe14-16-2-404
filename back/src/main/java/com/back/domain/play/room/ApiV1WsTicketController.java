package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.service.GameAppService;
import com.back.global.exception.ServiceException;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 로그인이 필요하다. SecurityConfig 의 "/api/*/**" 규칙으로 로그인하지 않으면 401-1
@RestController
@RequestMapping("/api/v1/ws-tickets")
@RequiredArgsConstructor
@Tag(name = "ApiV1WsTicketController", description = "API 웹소켓 입장권 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1WsTicketController {
    private final PlayTicketService playTicketService;
    private final GameAppService gameAppService;
    private final Rq rq;

    /**
     * @param gameAppId 들어갈 게임. 게임 방이 아닌 연결(DM 등)용이면 비운다
     * @param draft     테스트 플레이(초안) 방이면 true. 빼면 일반 방
     */
    // draft 를 Boolean 으로 둔다. boolean 이면 Jackson 3 이 빠진 값을 false 로 채우지 않고 본문 오류(400-1)를 낸다
    public record WsTicketReqBody(@Positive Long gameAppId, Boolean draft) {
        boolean draftOrFalse() {
            return Boolean.TRUE.equals(draft);
        }
    }

    public record WsTicketDto(String ticket, long expiresInSeconds) {
    }

    @PostMapping
    @Transactional(readOnly = true)
    @Operation(
            summary = "웹소켓 입장권 발급",
            description = "30초 동안 1번만 쓸 수 있다. 받은 입장권으로 /ws/play?ticket={입장권}에 연결하고, 다시 연결할 때는 새로 받는다. "
                    + "발행 전이거나 없는 게임은 404-1. 테스트 플레이(draft=true)는 게임 주인만 받을 수 있고 아니면 403-3. "
                    + "draft=true인데 gameAppId가 없으면 400-1"
    )
    public RsData<WsTicketDto> issue(@Valid @RequestBody WsTicketReqBody reqBody) {
        Member actor = rq.getActor();
        Long gameAppId = reqBody.gameAppId();
        boolean draft = reqBody.draftOrFalse();

        if (gameAppId == null) {
            if (draft) throw new ServiceException("400-1", "테스트 플레이 입장권에는 gameAppId가 필요합니다.");
        } else if (draft) {
            gameAppService.findDraft(actor, gameAppId); // 없으면 404-1, 주인이 아니면 403-3
        } else {
            gameAppService.findPublished(gameAppId); // 발행 전이거나 없으면 404-1
        }

        String ticket = playTicketService.issue(actor.getId(), actor.getName(), gameAppId, draft);
        return new RsData<>(
                "201-1",
                "웹소켓 입장권을 발급했습니다.",
                new WsTicketDto(ticket, PlayTicketService.TTL_MILLIS / 1000)
        );
    }
}
