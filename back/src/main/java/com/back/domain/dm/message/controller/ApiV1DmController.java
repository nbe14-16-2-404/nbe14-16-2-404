package com.back.domain.dm.message.controller;

import com.back.domain.dm.message.dto.DmMessageDto;
import com.back.domain.dm.message.dto.DmMessagePageDto;
import com.back.domain.dm.message.entity.DmMessage;
import com.back.domain.dm.message.service.DmService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 1:1 메시지(DM) API. 경로의 memberId는 대화 상대다. 로그인한 회원 자신의 대화만 다룬다.
 */
@RestController
@RequestMapping("/api/v1/dm/{memberId}/messages")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1DmController", description = "API DM 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1DmController {
    private final DmService dmService;
    private final Rq rq;

    /**
     * 메시지 보내기 요청.
     *
     * @param content 내용. 비어 있거나 공백뿐이면 안 되고, 앞뒤 공백은 지우지 않고 그대로 저장한다.
     *                NUL 문자는 PostgreSQL이 저장하지 못해 500이 되므로 미리 400-1로 막는다.
     */
    public record DmSendReqBody(
            @NotBlank @Size(max = DmMessage.MAX_CONTENT_LENGTH) @Pattern(regexp = "[^\\u0000]*") String content
    ) {
    }

    @PostMapping
    @Operation(
            summary = "DM 보내기",
            description = "친구에게만 보낼 수 있다. 받는 사람이 접속해 있으면 STOMP /user/queue/dm 으로 같은 모양의 메시지를 바로 받는다. "
                    + "자기 자신이거나 내용이 잘못되면 400-1, 친구가 아니면 403-7, 없는 회원이면 404-1"
    )
    public RsData<DmMessageDto> send(
            @PathVariable long memberId,
            @Valid @RequestBody DmSendReqBody reqBody
    ) {
        return new RsData<>("201-1", "메시지를 보냈습니다.", dmService.send(rq.getActor(), memberId, reqBody.content()));
    }

    @GetMapping
    @Operation(
            summary = "DM 기록",
            description = "상대와 주고받은 메시지를 최근 것부터 30개. 응답의 nextCursor를 cursor로 넘기면 더 오래된 메시지를 받고, "
                    + "nextCursor가 null이면 끝이다. 자기 자신이면 400-1, 없는 회원이면 404-1"
    )
    public RsData<DmMessagePageDto> getMessages(
            @PathVariable long memberId,
            @RequestParam(required = false) @Min(1) Long cursor
    ) {
        return new RsData<>("200-1", "메시지 기록입니다.", dmService.findMessages(rq.getActor(), memberId, cursor));
    }
}
