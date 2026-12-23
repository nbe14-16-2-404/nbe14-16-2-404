package com.back.domain.friend.friendship.controller;

import com.back.domain.friend.friendship.dto.FriendCandidateDto;
import com.back.domain.friend.friendship.dto.FriendDto;
import com.back.domain.friend.friendship.dto.FriendRequestDto;
import com.back.domain.friend.friendship.dto.PlayingGameDto;
import com.back.domain.friend.friendship.entity.Friendship;
import com.back.domain.friend.friendship.service.FriendshipService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.presence.PresenceService;
import com.back.global.exception.ServiceException;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 친구 목록, 받은·보낸 요청 목록, 회원 검색과 친구 요청·수락·거절·삭제 API.
 * 경로의 requestId와 friendshipId는 모두 Friendship의 id다. 요청이 수락되면 같은 행이 친구 관계가 된다.
 */
@RestController
@RequestMapping("/api/v1/friends")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1FriendController", description = "API 친구 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1FriendController {
    private final FriendshipService friendshipService;
    private final PresenceService presenceService;
    private final Rq rq;


    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "친구 목록", description = "수락된 친구만, 닉네임 순. online은 친구가 지금 접속해 있는지(STOMP 연결이 하나라도 있으면 true). 방에 들어가 있는 친구는 playingGame에 플레이 중인 게임이 나오고, 아니면 null")
    public RsData<PageDto<FriendDto>> getFriends(
            // 상한이 없으면 큰 page에서 500이 난다. 이유와 값은 PageDto.MAX_PAGE 참고
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        long actorId = rq.getActor().getId();

        Page<Friendship> friendships = friendshipService.findFriends(actorId, page, pageSize);

        // 친구마다 따로 묻지 않고, 이 쪽에 나온 친구를 한 번에 물어본다.
        List<Long> friendIds = friendships.getContent().stream()
                .map(friendship -> friendship.getOtherMember(actorId).getId())
                .toList();
        Map<Long, PlayingGameDto> playingGames = friendshipService.findPlayingGames(friendIds);
        Set<Long> onlineIds = presenceService.findOnline(friendIds);

        return new RsData<>(
                "200-1",
                "친구 목록입니다.",
                new PageDto<>(
                        friendships.map(friendship -> {
                            Member friend = friendship.getOtherMember(actorId);

                            return new FriendDto(friendship, friend, onlineIds.contains(friend.getId()), playingGames.get(friend.getId()));
                        })
                )
        );
    }

    @GetMapping("/requests/received")
    @Transactional(readOnly = true)
    @Operation(summary = "받은 친구 요청 목록", description = "아직 수락하지 않은 요청만, 최근에 받은 순. memberId·nickname은 요청을 보낸 사람")
    public RsData<PageDto<FriendRequestDto>> getReceivedRequests(
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        long actorId = rq.getActor().getId();

        return new RsData<>(
                "200-1",
                "받은 친구 요청 목록입니다.",
                new PageDto<>(
                        friendshipService.findReceivedRequests(actorId, page, pageSize)
                                .map(friendship -> new FriendRequestDto(friendship, friendship.getOtherMember(actorId)))
                )
        );
    }


    @GetMapping("/requests/sent")
    @Transactional(readOnly = true)
    @Operation(summary = "보낸 친구 요청 목록", description = "상대가 아직 수락하지 않은 요청만, 최근에 보낸 순. memberId·nickname은 요청을 받는 사람")
    public RsData<PageDto<FriendRequestDto>> getSentRequests(
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        long actorId = rq.getActor().getId();

        return new RsData<>(
                "200-1",
                "보낸 친구 요청 목록입니다.",
                new PageDto<>(
                        friendshipService.findSentRequests(actorId, page, pageSize)
                                .map(friendship -> new FriendRequestDto(friendship, friendship.getOtherMember(actorId)))
                )
        );
    }


    @GetMapping("/search")
    @Transactional(readOnly = true)
    @Operation(summary = "친구로 추가할 회원 검색", description = "닉네임에 검색어가 들어간 일반 회원(본인·운영 계정 제외). 검색어는 2~30자. 검색어와 똑같은 닉네임이 먼저 나온다. relation은 나와의 관계(NONE, FRIEND, REQUEST_SENT, REQUEST_RECEIVED), friendshipId는 관계가 없으면 null")
    public RsData<PageDto<FriendCandidateDto>> search(
            @RequestParam @NotBlank String nickname,
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        long actorId = rq.getActor().getId();

        // 길이는 앞뒤 공백을 뺀 뒤에 센다. (닉네임을 복사할 때 공백이 붙어도 되게)
        // 한 글자 검색은 흔한 글자로 회원 목록을 통째로 모을 수 있어 막고, 상한은 가입할 때의 닉네임 길이와 같다.
        String keyword = nickname.strip();

        if (keyword.length() < 2 || keyword.length() > 30)
            throw new ServiceException("400-1", "검색어는 2자 이상 30자 이하로 입력해 주세요.");

        Page<Member> members = friendshipService.searchMembers(actorId, keyword, page, pageSize);

        // 찾은 회원마다 따로 묻지 않고, 이 쪽에 나온 회원과의 관계를 한 번에 가져온다.
        Map<Long, Friendship> relations = friendshipService.findRelations(
                actorId,
                members.getContent().stream().map(Member::getId).toList()
        );

        return new RsData<>(
                "200-1",
                "회원 검색 결과입니다.",
                new PageDto<>(
                        members.map(member -> new FriendCandidateDto(member, relations.get(member.getId()), actorId))
                )
        );
    }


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
