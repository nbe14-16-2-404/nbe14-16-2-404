package com.back.domain.play.room;

import com.back.domain.member.member.entity.Member;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 로그인이 필요하다. SecurityConfig 의 "/api/*/**" 규칙으로 로그인하지 않으면 401-1
@RestController
@RequestMapping("/api/v1/game-apps/{gameAppId}/rooms")
@RequiredArgsConstructor
@Tag(name = "ApiV1RoomController", description = "API 게임 방 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1RoomController {
    private final RoomManager roomManager;
    private final Rq rq;

    /**
     * @param roomId   방 ID. 같이 하기의 roomId 와 같은 형식이지만, 비공개 방은 같이 하기로 들어갈 수 없다
     * @param roomCode 학생들에게 나눠 주는 6자리 방 코드. 입장권 발급(POST /api/v1/ws-tickets)에 roomCode 로 넣는다
     */
    public record PrivateRoomDto(String roomId, String roomCode) {
    }

    // 방은 DB가 아니라 서버 메모리에 열리므로 트랜잭션을 걸지 않는다. 맵·저장소를 읽는 부분은 각 서비스가 따로 연다
    @PostMapping
    @Operation(
            summary = "비공개 방 만들기",
            description = "수업용 비공개 방을 열고 6자리 방 코드를 준다. 로그인한 회원이면 누구나, 발행된 공개 게임에 만들 수 있다. "
                    + "코드를 아는 사람만 입장권 발급(roomCode)으로 들어오고, 빈자리 자동 배정과 같이 하기로는 들어갈 수 없다. "
                    + "만든 사람이 나가도 방은 남고, 아무도 없는 채로 10분이 지나면 닫힌다. "
                    + "한 회원은 한 게임에 비공개 방을 하나만 열 수 있다. 이미 연 방이 열려 있으면 그 방과 코드를 다시 준다. "
                    + "다시 발행한 뒤에는 그 방이 비어 있을 때만 새 버전의 방을 연다(사람이 있으면 같은 코드). "
                    + "방 인원은 게임의 한 방 최대 인원(만든 사람 포함)과 같다. "
                    + "발행 전이거나 비공개 처리됐거나 없는 게임은 404-1"
    )
    public RsData<PrivateRoomDto> create(@PathVariable long gameAppId) {
        Member actor = rq.getActor();
        RoomManager.PrivateRoom room = roomManager.createPrivateRoom(gameAppId, actor.getId()); // 없거나 공개가 아니면 404-1

        return new RsData<>(
                "201-1",
                "비공개 방을 만들었습니다.",
                new PrivateRoomDto(room.roomId(), room.code())
        );
    }
}
