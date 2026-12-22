package com.back.domain.friend.friendship.controller;

import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 친구 요청·수락·거절·삭제 API.
 * 경로의 requestId와 friendshipId는 모두 Friendship의 id다. 요청이 수락되면 같은 행이 친구 관계가 된다.
 */
@RestController
@RequestMapping("/api/v1/friends")
@RequiredArgsConstructor
@Tag(name = "ApiV1FriendController", description = "API 친구 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1FriendController {
    private final FriendshipService friendshipService;
    private final Rq rq;


    public record FriendRequestReqBody(
            @NotNull
            @Positive
            Long memberId
    ) {
    }

    @PostMapping("/requests")
    @Transactional
    @Operation(summary = "친구 요청", description = "응답 data는 친구 요청 ID. 자기 자신이면 400-1, 없는 회원이면 404-1, 이미 친구면 409-3, 둘 사이에 요청이 이미 있으면 409-4")
    public RsData<Long> request(
            @Valid @RequestBody FriendRequestReqBody reqBody
    ) {
        Member actor = rq.getActorFromDb();

        Friendship friendship = friendshipService.request(actor, reqBody.memberId());

        return new RsData<>(
                "201-1",
                "%s님에게 친구 요청을 보냈습니다.".formatted(friendship.getReceiver().getName()),
                friendship.getId()
        );
    }


    @PostMapping("/requests/{requestId}/accept")
    @Transactional
    @Operation(summary = "친구 요청 수락", description = "요청을 받은 사람이 아니면 403-2, 이미 친구면 409-3")
    public RsData<Void> accept(
            @PathVariable long requestId
    ) {
        Member actor = rq.getActor();

        Friendship friendship = friendshipService.findById(requestId).get();
        friendship.checkActorCanAccept(actor);

        friendshipService.accept(friendship);

        return new RsData<>(
                "200-1",
                "%s님과 친구가 되었습니다.".formatted(friendship.getRequester().getName())
        );
    }


    @PostMapping("/requests/{requestId}/reject")
    @Transactional
    @Operation(summary = "친구 요청 거절", description = "요청을 받은 사람이 아니면 403-2, 이미 친구면 409-3. 거절하면 요청이 지워진다.")
    public RsData<Void> reject(
            @PathVariable long requestId
    ) {
        Member actor = rq.getActor();

        Friendship friendship = friendshipService.findById(requestId).get();
        friendship.checkActorCanReject(actor);

        String requesterName = friendship.getRequester().getName();
        friendshipService.reject(friendship);

        return new RsData<>(
                "200-1",
                "%s님의 친구 요청을 거절했습니다.".formatted(requesterName)
        );
    }


    @DeleteMapping("/{friendshipId}")
    @Transactional
    @Operation(summary = "친구 삭제·요청 취소", description = "친구를 끊거나, 수락 전인 요청을 지운다. 그 관계의 두 회원이 아니면 403-2")
    public RsData<Void> delete(
            @PathVariable long friendshipId
    ) {
        Member actor = rq.getActor();

        Friendship friendship = friendshipService.findById(friendshipId).get();
        friendship.checkActorCanDelete(actor);

        boolean wasAccepted = friendship.isAccepted();
        friendshipService.delete(friendship);

        return new RsData<>(
                "200-1",
                wasAccepted ? "친구를 삭제했습니다." : "친구 요청을 삭제했습니다."
        );
    }
}
