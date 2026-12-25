package com.back.domain.dm.read.controller;

import com.back.domain.dm.read.dto.DmReadDto;
import com.back.domain.dm.read.dto.DmUnreadDto;
import com.back.domain.dm.read.service.DmReadService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * DM 읽음 API. 로그인한 회원 자신의 읽은 곳과 안 읽은 개수만 다룬다.
 */
@RestController
@RequestMapping("/api/v1/dm")
@RequiredArgsConstructor
@Tag(name = "ApiV1DmReadController", description = "API DM 읽음 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1DmReadController {
    private final DmReadService dmReadService;
    private final Rq rq;

    @GetMapping("/unread")
    @Operation(
            summary = "DM 안 읽은 개수",
            description = "지금 친구인 상대에게서 받고 아직 읽음으로 표시하지 않은 메시지의 개수. 안 읽은 것이 있는 상대만 준다. "
                    + "내가 보낸 메시지는 세지 않는다."
    )
    public RsData<DmUnreadDto> getDmUnread() {
        return new RsData<>("200-1", "안 읽은 메시지 개수입니다.", dmReadService.findUnread(rq.getActor()));
    }

    /**
     * 읽음 표시 요청.
     *
     * @param messageId 화면이 보여 준 마지막 메시지의 id
     */
    public record DmMarkReadReqBody(@NotNull @Min(1) Long messageId) {
    }

    @PutMapping("/{memberId}/read")
    @Operation(
            summary = "DM 읽음 표시",
            description = "상대와의 대화를 messageId까지 읽은 것으로 표시한다. 읽은 곳은 앞으로만 가서, 여러 번 보내거나 "
                    + "더 오래된 id를 보내도 된다. 응답의 unreadCount는 표시한 뒤 이 상대에게서 남은 안 읽은 개수다. "
                    + "자기 자신이거나 값이 잘못되면 400-1, 없는 회원이면 404-1"
    )
    public RsData<DmReadDto> markDmRead(
            @PathVariable long memberId,
            @Valid @RequestBody DmMarkReadReqBody reqBody
    ) {
        return new RsData<>(
                "200-1",
                "읽음으로 표시했습니다.",
                dmReadService.markRead(rq.getActor(), memberId, reqBody.messageId())
        );
    }
}
