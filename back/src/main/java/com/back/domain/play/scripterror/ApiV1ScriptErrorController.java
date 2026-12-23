package com.back.domain.play.scripterror;

import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/game-apps/{gameId}/script-errors")
@RequiredArgsConstructor
@Tag(name = "ApiV1ScriptErrorController", description = "API 공개 게임 스크립트 오류 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1ScriptErrorController {
    private final ScriptErrorService scriptErrorService;
    private final Rq rq;

    @GetMapping
    @Operation(summary = "공개 게임에서 난 스크립트 오류 목록", description = "최근에 난 것부터 최대 20종류. 같은 버전의 같은 오류는 횟수로 묶는다. 오류가 나고 몇 초 뒤에 보인다. 주인이 아니면 403-3")
    public RsData<List<ScriptErrorDto>> getErrors(@PathVariable long gameId) {
        return new RsData<>("200-1", "스크립트 오류 목록입니다.", scriptErrorService.findAll(rq.getActor(), gameId));
    }

    @DeleteMapping
    @Operation(summary = "스크립트 오류 목록 비우기", description = "주인이 아니면 403-3")
    public RsData<Void> clear(@PathVariable long gameId) {
        scriptErrorService.clear(rq.getActor(), gameId);
        return new RsData<>("200-1", "스크립트 오류 목록을 비웠습니다.");
    }
}
