package com.back.domain.play.datastore;

import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/game-apps/{gameId}/draft/datastore")
@RequiredArgsConstructor
@Tag(name = "ApiV1DraftDataController", description = "API 테스트 플레이 저장값 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1DraftDataController {
    private final DraftDataService draftDataService;
    private final Rq rq;

    @GetMapping
    @Operation(summary = "테스트 플레이에서 저장한 값 목록", description = "스크립트가 datastore.set으로 저장한 값. 키 순서로 최대 1,000개. 긴 값은 앞 200자만 주고 length에 전체 글자 수를 담는다. 공개 게임의 저장값은 나오지 않는다. 없는 게임이면 404-1, 주인이 아니면 403-3")
    public RsData<List<DraftDataDto>> getEntries(@PathVariable long gameId) {
        return new RsData<>("200-1", "테스트 저장값 목록입니다.", draftDataService.findAll(rq.getActor(), gameId));
    }

    @DeleteMapping
    @Operation(summary = "테스트 플레이 저장값 비우기", description = "공개 게임의 저장값은 그대로다. 되돌릴 수 없다. 없는 게임이면 404-1, 주인이 아니면 403-3")
    public RsData<Void> clear(@PathVariable long gameId) {
        draftDataService.clear(rq.getActor(), gameId);
        return new RsData<>("200-1", "테스트 저장값을 비웠습니다.");
    }
}
