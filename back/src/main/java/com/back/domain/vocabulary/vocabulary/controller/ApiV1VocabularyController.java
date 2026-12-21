package com.back.domain.vocabulary.vocabulary.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.vocabulary.vocabulary.dto.VocabularyDto;
import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.global.rq.Rq;
import com.back.global.rsData.RsData;
import com.back.standard.dto.PageDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/vocabularies")
@RequiredArgsConstructor
@Validated
@Tag(name = "ApiV1VocabularyController", description = "API 단어장 컨트롤러")
@SecurityRequirement(name = "bearerAuth")
public class ApiV1VocabularyController {
    private final VocabularyService vocabularyService;
    private final Rq rq;


    @GetMapping
    @Transactional(readOnly = true)
    @Operation(summary = "내 단어장 목록", description = "최근 저장 순. isMemorized·kw(단어 이름 포함 검색)는 선택.")
    public RsData<PageDto<VocabularyDto>> getItems(
            // 상한이 없으면 큰 page에서 500이 난다. 이유와 값은 PageDto.MAX_PAGE 참고
            @RequestParam(defaultValue = "1") @Min(1) @Max(PageDto.MAX_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(required = false) Boolean isMemorized,
            @RequestParam(required = false) String kw
    ) {
        Member actor = rq.getActor();

        return new RsData<>(
                "200-1",
                "단어장 목록입니다.",
                new PageDto<>(
                        vocabularyService.findPage(actor.getId(), isMemorized, kw, page, pageSize)
                                .map(VocabularyDto::new)
                )
        );
    }


    @GetMapping("/saved-word-ids")
    @Transactional(readOnly = true)
    @Operation(summary = "저장한 단어 ID", description = "wordIds 중 내 단어장에 있는 단어의 ID. 한 번에 200개까지. 대전·결과 화면의 저장 버튼 초기 상태용.")
    public RsData<List<Long>> getSavedWordIds(
            @RequestParam(defaultValue = "") @Size(max = 200) List<Long> wordIds
    ) {
        Member actor = rq.getActor();

        return new RsData<>(
                "200-1",
                "저장한 단어 ID 목록입니다.",
                vocabularyService.findSavedWordIds(actor.getId(), wordIds)
        );
    }


    public record VocabularyCreateReqBody(
            @NotNull
            @Positive
            Long wordId
    ) {
    }

    @PostMapping
    @Transactional
    @Operation(summary = "단어장에 추가", description = "이미 있는 단어면 409-2")
    public RsData<VocabularyDto> add(
            @Valid @RequestBody VocabularyCreateReqBody reqBody
    ) {
        Member actor = rq.getActorFromDb();

        Vocabulary vocabulary = vocabularyService.add(actor, reqBody.wordId());

        return new RsData<>(
                "201-1",
                "'%s'을(를) 단어장에 추가했습니다.".formatted(vocabulary.getWord().getName()),
                new VocabularyDto(vocabulary)
        );
    }


    public record VocabularyModifyReqBody(
            @NotNull
            Boolean isMemorized
    ) {
    }

    @PatchMapping("/{id}")
    @Transactional
    @Operation(summary = "암기 상태 변경", description = "본인 단어장 항목이 아니면 403-2")
    public RsData<VocabularyDto> modify(
            @PathVariable long id,
            @Valid @RequestBody VocabularyModifyReqBody reqBody
    ) {
        Member actor = rq.getActor();

        Vocabulary vocabulary = vocabularyService.findById(id).get();
        vocabulary.checkActorCanModify(actor);

        vocabularyService.modifyMemorized(vocabulary, reqBody.isMemorized());

        return new RsData<>(
                "200-1",
                "'%s'의 암기 상태를 변경했습니다.".formatted(vocabulary.getWord().getName()),
                new VocabularyDto(vocabulary)
        );
    }


    @DeleteMapping("/{id}")
    @Transactional
    @Operation(summary = "단어장에서 삭제", description = "본인 단어장 항목이 아니면 403-2")
    public RsData<Void> delete(
            @PathVariable long id
    ) {
        Member actor = rq.getActor();

        Vocabulary vocabulary = vocabularyService.findById(id).get();
        vocabulary.checkActorCanDelete(actor);

        String wordName = vocabulary.getWord().getName();
        vocabularyService.delete(vocabulary);

        return new RsData<>(
                "200-1",
                "'%s'을(를) 단어장에서 삭제했습니다.".formatted(wordName)
        );
    }
}
