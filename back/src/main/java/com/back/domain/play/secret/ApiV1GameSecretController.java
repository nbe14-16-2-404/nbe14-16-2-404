package com.back.domain.play.secret;

import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/game-apps/{gameId}/secrets")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1GameSecretController", description = "API 게임 비밀키 컨트롤러 (값은 응답하지 않는다)")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameSecretController {
    private static final String NAME_PATTERN = "[A-Z][A-Z0-9_]{0,39}";

    private final GameSecretService gameSecretService;
    private final Rq rq;

    @GetMapping
    @Operation(summary = "비밀키 이름 목록", description = "usable이 false면 서버가 값을 풀 수 없어 쓰이지 않는다. 암호화 키가 바뀌었으면 값을 다시 등록해야 하고, 서버에 키가 없으면 키부터 설정해야 한다. 주인이 아니면 403-3, 없는 게임은 404-1")
    public RsData<List<GameSecretDto>> getSecrets(@PathVariable long gameId) {
        return new RsData<>("200-1", "비밀키 이름 목록입니다.", gameSecretService.findAll(rq.getActor(), gameId));
    }

    public record GameSecretPutReqBody(@NotBlank @Size(max = 500) String value) {
        // record의 기본 toString은 값을 그대로 찍는다. 로그에 비밀키가 남지 않게 가린다.
        @Override
        public String toString() {
            return "GameSecretPutReqBody[value=***]";
        }
    }

    @PutMapping("/{name}")
    @Operation(summary = "비밀키 등록·변경", description = "이름은 대문자로 시작하고 대문자·숫자·_만 40자까지 (예: STDICT_KEY). 저장한 뒤의 전체 목록을 준다. 주인이 아니면 403-3, 없는 게임은 404-1, 서버에 암호화 키가 없으면 503-2")
    public RsData<List<GameSecretDto>> put(
            @PathVariable long gameId,
            // message를 직접 쓰면 GlobalExceptionHandler가 메시지 형식을 해석하지 못해 500이 난다. 기본 메시지를 쓴다.
            @PathVariable @Pattern(regexp = NAME_PATTERN) String name,
            @Valid @RequestBody GameSecretPutReqBody reqBody
    ) {
        return new RsData<>("200-1", "비밀키를 저장했습니다.",
                gameSecretService.put(rq.getActor(), gameId, name, reqBody.value().strip()));
    }

    @DeleteMapping("/{name}")
    @Operation(summary = "비밀키 삭제", description = "삭제한 뒤의 전체 목록을 준다. 주인이 아니면 403-3, 없는 게임이나 없는 비밀키는 404-1")
    public RsData<List<GameSecretDto>> delete(@PathVariable long gameId, @PathVariable String name) {
        return new RsData<>("200-1", "비밀키를 삭제했습니다.", gameSecretService.delete(rq.getActor(), gameId, name));
    }
}
