package com.back.domain.play.game.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.play.game.dto.GameAppDto;
import com.back.domain.play.game.dto.GameDraftDto;
import com.back.domain.play.game.dto.GameTemplateDto;
import com.back.domain.play.game.dto.MyGameAppDto;
import com.back.domain.play.game.dto.GameVersionDto;
import com.back.domain.play.game.dto.PublicGameAppDto;
import com.back.domain.play.game.entity.GameApp;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.sample.GameSampleService;
import com.back.domain.play.game.service.GameAppDeleteService;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.game.service.PlayingCounter;
import com.back.domain.play.playcount.PlayCount;
import com.back.domain.play.playcount.PlayCountService;
import com.back.global.exception.ServiceException;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

// v1 끝말잇기 대전이 /api/v1/games를 쓰고 있어, 회원이 만든 게임은 /api/v1/game-apps로 나눴다.
@RestController
@RequestMapping("/api/v1/game-apps")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1GameAppController", description = "API 회원 제작 게임 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1GameAppController {
    private final GameAppService gameAppService;
    private final GameAppDeleteService gameAppDeleteService;
    private final GameSampleService gameSampleService;
    private final PlayingCounter playingCounter;
    private final PlayCountService playCountService;
    private final Rq rq;


    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "공개 게임 목록", description = "최근 발행 순. kw를 넣으면 이름에 그 말이 들어간 게임만 준다(대소문자 구분 없음). 로그인 없이 볼 수 있다. playingCount는 지금 공개 방에서 플레이 중인 인원")
    public RsData<PageDto<PublicGameAppDto>> getItems(
            @RequestParam(defaultValue = "") @Size(max = 40) String kw,
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        Page<GameApp> games = gameAppService.searchPublishedPage(kw, page, pageSize);
        Map<Long, Integer> playing = playingCounter.countPlaying(games.map(GameApp::getId).getContent());
        return new RsData<>(
                "200-1",
                "공개 게임 목록입니다.",
                new PageDto<>(games.map(game -> new PublicGameAppDto(new GameAppDto(game), playing.getOrDefault(game.getId(), 0))))
        );
    }

    @GetMapping("/mine")
    @Transactional(readOnly = true)
    @Operation(summary = "내가 만든 게임 목록", description = "발행 전 게임도 포함. 최근에 만든 순. plays와 players는 주인을 뺀 플레이 횟수와 회원 수")
    public RsData<PageDto<MyGameAppDto>> getMyItems(
            @RequestParam(defaultValue = "1") @Min(1) @Max(1000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize
    ) {
        Page<GameApp> games = gameAppService.findMyPage(rq.getActor(), page, pageSize);
        Map<Long, PlayCount> counts = playCountService.count(games.map(GameApp::getId).getContent());

        return new RsData<>(
                "200-1",
                "내가 만든 게임 목록입니다.",
                new PageDto<>(games.map(game -> new MyGameAppDto(game, counts.get(game.getId()))))
        );
    }

    @GetMapping("/recent")
    @Transactional(readOnly = true)
    @Operation(summary = "최근 플레이한 게임 목록", description = "내가 플레이한 공개 게임을 마지막 플레이 시각 순으로 6개까지. 내가 만든 게임은 플레이를 기록하지 않아 나오지 않는다")
    public RsData<List<PublicGameAppDto>> getRecentItems() {
        List<GameApp> games = playCountService.findRecentGames(rq.getActor().getId());
        Map<Long, Integer> playing = playingCounter.countPlaying(games.stream().map(GameApp::getId).toList());

        return new RsData<>(
                "200-1",
                "최근 플레이한 게임 목록입니다.",
                games.stream().map(game -> new PublicGameAppDto(new GameAppDto(game), playing.getOrDefault(game.getId(), 0))).toList()
        );
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    @Operation(summary = "공개 게임 상세", description = "발행 전이거나 비공개인 게임은 404-1. 로그인 없이 볼 수 있다. playingCount는 지금 공개 방에서 플레이 중인 인원")
    public RsData<PublicGameAppDto> getItem(@PathVariable long id) {
        GameAppDto game = new GameAppDto(gameAppService.findPublished(id));
        int playingCount = playingCounter.countPlaying(List.of(id)).getOrDefault(id, 0);
        return new RsData<>("200-1", "게임 정보입니다.", new PublicGameAppDto(game, playingCount));
    }


    @GetMapping("/templates")
    @Operation(summary = "새 게임 템플릿 목록", description = "게임을 만들 때 name을 template으로 보낸다.")
    public RsData<List<GameTemplateDto>> getTemplates() {
        return new RsData<>("200-1", "템플릿 목록입니다.", gameSampleService.findTemplates());
    }

    public record GameCreateReqBody(
            @NotBlank @Size(max = 40) String title,
            @Size(max = 500) String description,
            @Pattern(regexp = "2d|3d") String dimension,
            @Size(max = 40) String template
    ) {
    }

    @PostMapping
    @Transactional
    @Operation(summary = "게임 만들기", description = "template을 보내면 그 템플릿을 복사하고(dimension은 무시), 없으면 dimension의 빈 맵으로 시작한다. 둘 다 없으면 400-1")
    public RsData<GameAppDto> create(@Valid @RequestBody GameCreateReqBody reqBody) {
        Member actor = rq.getActorFromDb();
        String description = reqBody.description() == null ? "" : reqBody.description();
        if (reqBody.template() == null && reqBody.dimension() == null)
            throw new ServiceException("400-1", "dimension과 template 중 하나는 있어야 합니다.");

        GameApp gameApp = reqBody.template() == null
                ? gameAppService.create(actor, reqBody.title(), description, Place.template(reqBody.dimension()))
                : gameAppService.createFromTemplate(actor, reqBody.title(), description, reqBody.template());

        return new RsData<>("201-1", "'%s' 게임을 만들었습니다.".formatted(gameApp.getTitle()), new GameAppDto(gameApp));
    }


    @PostMapping("/{id}/duplicate")
    @Transactional
    @Operation(summary = "게임 복제", description = "초안의 맵·스크립트·허용 도메인을 복사해 발행 전인 새 게임을 만든다. 상품·비밀키·저장값은 복사하지 않는다. "
            + "주인이 아니면 403-3, 비공개 처리된 게임 403-4")
    public RsData<GameAppDto> duplicate(@PathVariable long id) {
        GameApp gameApp = gameAppService.duplicate(rq.getActor(), id);

        return new RsData<>("201-1", "'%s' 게임을 만들었습니다.".formatted(gameApp.getTitle()), new GameAppDto(gameApp));
    }

    @GetMapping("/{id}/draft")
    @Operation(summary = "초안 조회 (에디터)", description = "맵·스크립트·허용 도메인. 주인이 아니면 403-3")
    public RsData<GameDraftDto> getDraft(@PathVariable long id) {
        return new RsData<>("200-1", "초안입니다.", gameAppService.findDraft(rq.getActor(), id));
    }

    @GetMapping("/{id}/versions")
    @Operation(summary = "발행한 버전 목록 (에디터)", description = "최근 발행한 것부터 50개까지. 주인이 아니면 403-3")
    public RsData<List<GameVersionDto>> getVersions(@PathVariable long id) {
        return new RsData<>("200-1", "발행한 버전 목록입니다.", gameAppService.findPublishedVersions(rq.getActor(), id));
    }

    @GetMapping("/{id}/versions/{version}")
    @Operation(summary = "발행한 버전 내용 (에디터)", description = "초안 조회와 같은 모양. 없는 버전이면 404-1, 주인이 아니면 403-3")
    public RsData<GameDraftDto> getVersion(@PathVariable long id, @PathVariable int version) {
        return new RsData<>("200-1", "버전 %d입니다.".formatted(version), gameAppService.findPublishedVersion(rq.getActor(), id, version));
    }

    public record GameDraftSaveReqBody(
            @NotBlank @Size(max = 40) String title,
            @NotNull @Size(max = 500) String description,
            @NotNull List<String> allowedHosts,
            @NotNull Place place,
            @Schema(description = "고치기 시작한 초안의 savedAt. 비우면 그사이 바뀌었는지 보지 않고 덮어쓴다", nullable = true)
            LocalDateTime baseSavedAt
    ) {
    }

    @PutMapping("/{id}/draft")
    @Operation(summary = "초안 저장", description = "문법 오류가 있어도 저장하고 scriptError로 알려준다. 주인이 아니면 403-3, "
            + "baseSavedAt이 지금 초안의 savedAt과 다르면(다른 곳에서 먼저 저장했으면) 409-11")
    public RsData<GameDraftDto> saveDraft(@PathVariable long id, @Valid @RequestBody GameDraftSaveReqBody reqBody) {
        GameDraftDto draft = gameAppService.saveDraft(
                rq.getActor(), id, reqBody.title(), reqBody.description(), reqBody.allowedHosts(), reqBody.place(),
                reqBody.baseSavedAt());

        return new RsData<>(
                "200-1",
                draft.scriptError() == null ? "초안을 저장했습니다." : "초안을 저장했습니다. 스크립트에 문법 오류가 있습니다.",
                draft
        );
    }

    public record GamePublishReqBody(
            @Schema(description = "발행하려는 초안의 savedAt. 비우면 그사이 바뀌었는지 보지 않고 지금 초안을 발행한다", nullable = true)
            LocalDateTime baseSavedAt
    ) {
    }

    @PostMapping("/{id}/publish")
    @Transactional
    @Operation(summary = "발행", description = "초안을 새 공개 버전으로 복사한다. 문법 오류 400-9, 주인이 아니면 403-3, 비공개 처리된 게임 403-4, "
            + "baseSavedAt이 지금 초안의 savedAt과 다르면(다른 곳에서 먼저 저장했으면) 409-11. 본문은 보내지 않아도 된다")
    public RsData<GameAppDto> publish(@PathVariable long id, @RequestBody(required = false) GamePublishReqBody reqBody) {
        GameApp gameApp = gameAppService.publish(rq.getActor(), id, reqBody == null ? null : reqBody.baseSavedAt());

        return new RsData<>("200-1", "버전 %d을(를) 발행했습니다.".formatted(gameApp.getPublishedVersion()), new GameAppDto(gameApp));
    }

    @PostMapping("/{id}/unpublish")
    @Transactional
    @Operation(summary = "공개 내리기", description = "목록·상세에서 빠지고 열려 있는 방도 닫힌다. 상품도 팔지 않는다. 기록·저장값·버전은 남는다. "
            + "이미 내렸으면 그대로 200. 발행한 적이 없으면 400-1, 주인이 아니면 403-3, 비공개 처리된 게임 403-4")
    public RsData<GameAppDto> unpublish(@PathVariable long id) {
        return new RsData<>("200-1", "게임의 공개를 내렸습니다.", new GameAppDto(gameAppService.unpublish(rq.getActor(), id)));
    }

    @PostMapping("/{id}/republish")
    @Transactional
    @Operation(summary = "다시 공개", description = "마지막으로 발행한 버전이 그대로 다시 공개된다. "
            + "이미 공개 중이면 그대로 200. 발행한 적이 없으면 400-1, 주인이 아니면 403-3, 비공개 처리된 게임 403-4")
    public RsData<GameAppDto> republish(@PathVariable long id) {
        return new RsData<>("200-1", "게임을 다시 공개했습니다.", new GameAppDto(gameAppService.republish(rq.getActor(), id)));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "발행 전 게임 삭제", description = "초안·비밀키·저장값을 함께 지운다. 되돌릴 수 없다. "
            + "주인이 아니면 403-3, 발행했거나 비공개 처리됐거나 상품이 있거나 테스트 플레이 중이면 409-8")
    public RsData<Void> delete(@PathVariable long id) {
        gameAppDeleteService.delete(rq.getActor(), id);

        return new RsData<>("200-1", "게임을 삭제했습니다.");
    }
}
