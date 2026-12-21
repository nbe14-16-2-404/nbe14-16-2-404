package com.back.domain.vocabulary.vocabulary.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.vocabulary.vocabulary.entity.Vocabulary;
import com.back.domain.vocabulary.vocabulary.service.VocabularyService;
import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1VocabularyControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private MemberService memberService;
    @Autowired
    private VocabularyService vocabularyService;
    @Autowired
    private WordRepository wordRepository;

    private Member user1;
    private Member user2;
    private Word apple;
    private Word fruit;
    private Word diary;
    private Word train;

    @BeforeEach
    void setUp() {
        user1 = memberService.findByUsername("user1").get();
        user2 = memberService.findByUsername("user2").get();

        apple = createWord("사과", "사과나무의 열매.");
        fruit = createWord("과일", "사람이 먹을 수 있는 나무 따위의 열매.");
        diary = createWord("일기", "날마다 겪은 일이나 생각, 느낌 따위를 적는 개인의 기록.");
        train = createWord("기차", "궤도 위를 운행하는 차량.");
    }

    // B 담당 Word가 머지되면 생성 방식이 바뀔 수 있어, 단어 만들기는 이 메서드 한 곳에 모은다.
    private Word createWord(String name, String meaning) {
        return wordRepository.save(new Word("TEST-" + name, name, meaning, "명사"));
    }

    // user1 단어장: 사과(외움) → 과일 → 일기 순으로 저장. user2 단어장: 사과
    private void saveSampleVocabularies() {
        vocabularyService.add(user1, apple.getId()).modifyMemorized(true);
        vocabularyService.add(user1, fruit.getId());
        vocabularyService.add(user1, diary.getId());
        vocabularyService.add(user2, apple.getId());
    }

    private ResultActions postVocabulary(String body) throws Exception {
        return mvc
                .perform(
                        post("/api/v1/vocabularies")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andDo(print());
    }


    @Test
    @DisplayName("단어장 추가")
    @WithUserDetails("user1")
    void t1() throws Exception {
        ResultActions resultActions = postVocabulary("""
                {"wordId": %d}
                """.formatted(train.getId()));

        resultActions
                .andExpect(handler().handlerType(ApiV1VocabularyController.class))
                .andExpect(handler().methodName("add"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.msg").value("'기차'을(를) 단어장에 추가했습니다."))
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.word.id").value(train.getId()))
                .andExpect(jsonPath("$.data.word.name").value("기차"))
                .andExpect(jsonPath("$.data.word.meaning").value("궤도 위를 운행하는 차량."))
                .andExpect(jsonPath("$.data.word.partOfSpeech").value("명사"))
                .andExpect(jsonPath("$.data.isMemorized").value(false))
                .andExpect(jsonPath("$.data.createdAt").exists());

        assertThat(vocabularyService.findPage(user1.getId(), null, null, 1, 20).getTotalElements())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("단어장 추가, 이미 있는 단어면 409-2")
    @WithUserDetails("user1")
    void t2() throws Exception {
        saveSampleVocabularies();

        postVocabulary("""
                {"wordId": %d}
                """.formatted(apple.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-2"))
                .andExpect(jsonPath("$.msg").value("'사과'은(는) 이미 단어장에 있습니다."));
    }

    @Test
    @DisplayName("단어장 추가, 다른 회원이 저장한 단어는 내 단어장에 추가할 수 있다")
    @WithUserDetails("user2")
    void t3() throws Exception {
        saveSampleVocabularies();

        // user2는 사과만 있으므로 과일은 추가된다.
        postVocabulary("""
                {"wordId": %d}
                """.formatted(fruit.getId()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"));
    }

    @Test
    @DisplayName("단어장 추가, 없는 단어면 404-1")
    @WithUserDetails("user1")
    void t4() throws Exception {
        postVocabulary("""
                {"wordId": 999999}
                """)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("단어장 추가, wordId가 없으면 400-1")
    @WithUserDetails("user1")
    void t5() throws Exception {
        postVocabulary("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg", startsWith("wordId-NotNull")));
    }

    @Test
    @DisplayName("단어장 목록, 최근 저장 순 페이징 (내 단어만)")
    @WithUserDetails("user1")
    void t6() throws Exception {
        saveSampleVocabularies();

        mvc
                .perform(get("/api/v1/vocabularies?page=1&pageSize=2"))
                .andDo(print())
                .andExpect(handler().methodName("getItems"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].word.name").value("일기"))
                .andExpect(jsonPath("$.data.content[1].word.name").value("과일"))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(2))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));

        mvc
                .perform(get("/api/v1/vocabularies?page=2&pageSize=2"))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].word.name").value("사과"))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2));
    }

    @Test
    @DisplayName("단어장 목록, 파라미터 없으면 page=1, pageSize=20")
    @WithUserDetails("user1")
    void t7() throws Exception {
        saveSampleVocabularies();

        mvc
                .perform(get("/api/v1/vocabularies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(20))
                .andExpect(jsonPath("$.data.content.length()").value(3));
    }

    @Test
    @DisplayName("단어장 목록, 암기 상태 필터")
    @WithUserDetails("user1")
    void t8() throws Exception {
        saveSampleVocabularies();

        mvc
                .perform(get("/api/v1/vocabularies?isMemorized=true"))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].word.name").value("사과"))
                .andExpect(jsonPath("$.data.content[0].isMemorized").value(true));

        mvc
                .perform(get("/api/v1/vocabularies?isMemorized=false"))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2));
    }

    @Test
    @DisplayName("단어장 목록, 단어 이름 검색")
    @WithUserDetails("user1")
    void t9() throws Exception {
        saveSampleVocabularies();

        // '과'가 들어간 단어: 사과, 과일
        mvc
                .perform(get("/api/v1/vocabularies?kw=과"))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].word.name").value("과일"))
                .andExpect(jsonPath("$.data.content[1].word.name").value("사과"));

        // 검색어와 암기 상태를 함께 쓰면 둘 다 만족하는 것만
        mvc
                .perform(get("/api/v1/vocabularies?kw=과&isMemorized=false"))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].word.name").value("과일"));
    }

    @Test
    @DisplayName("단어장 목록, page(1~1000)·pageSize(1~100)가 범위를 벗어나면 400-1")
    @WithUserDetails("user1")
    void t10() throws Exception {
        mvc
                .perform(get("/api/v1/vocabularies?page=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        mvc
                .perform(get("/api/v1/vocabularies?pageSize=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        mvc
                .perform(get("/api/v1/vocabularies?pageSize=101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        // page × pageSize(건너뛸 개수)가 int 범위를 넘는 값. 상한이 없으면 500-1이 난다. (WORD-65)
        mvc
                .perform(get("/api/v1/vocabularies?page=21474838&pageSize=100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        mvc
                .perform(get("/api/v1/vocabularies?page=1001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        // 상한(1000)까지는 정상 응답이다. 데이터가 없는 쪽이라 빈 목록이 온다.
        mvc
                .perform(get("/api/v1/vocabularies?page=1000"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("암기 상태 변경")
    @WithUserDetails("user1")
    void t11() throws Exception {
        Vocabulary vocabulary = vocabularyService.add(user1, fruit.getId());

        mvc
                .perform(
                        patch("/api/v1/vocabularies/" + vocabulary.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"isMemorized": true}
                                        """)
                )
                .andDo(print())
                .andExpect(handler().methodName("modify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("'과일'의 암기 상태를 변경했습니다."))
                .andExpect(jsonPath("$.data.id").value(vocabulary.getId()))
                .andExpect(jsonPath("$.data.isMemorized").value(true));

        assertThat(vocabularyService.findById(vocabulary.getId()).get().isMemorized()).isTrue();
    }

    @Test
    @DisplayName("암기 상태 변경, 남의 단어장이면 403-2")
    @WithUserDetails("user2")
    void t12() throws Exception {
        Vocabulary vocabularyOfUser1 = vocabularyService.add(user1, fruit.getId());

        mvc
                .perform(
                        patch("/api/v1/vocabularies/" + vocabularyOfUser1.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"isMemorized": true}
                                        """)
                )
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(vocabularyService.findById(vocabularyOfUser1.getId()).get().isMemorized()).isFalse();
    }

    @Test
    @DisplayName("암기 상태 변경, isMemorized가 없으면 400-1")
    @WithUserDetails("user1")
    void t13() throws Exception {
        Vocabulary vocabulary = vocabularyService.add(user1, fruit.getId());

        mvc
                .perform(
                        patch("/api/v1/vocabularies/" + vocabulary.getId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("단어장 삭제")
    @WithUserDetails("user1")
    void t14() throws Exception {
        Vocabulary vocabulary = vocabularyService.add(user1, diary.getId());

        mvc
                .perform(delete("/api/v1/vocabularies/" + vocabulary.getId()))
                .andDo(print())
                .andExpect(handler().methodName("delete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("'일기'을(를) 단어장에서 삭제했습니다."))
                .andExpect(jsonPath("$.data").doesNotExist());

        assertThat(vocabularyService.findById(vocabulary.getId())).isEmpty();
    }

    @Test
    @DisplayName("단어장 삭제, 남의 단어장이면 403-2")
    @WithUserDetails("user2")
    void t15() throws Exception {
        Vocabulary vocabularyOfUser1 = vocabularyService.add(user1, diary.getId());

        mvc
                .perform(delete("/api/v1/vocabularies/" + vocabularyOfUser1.getId()))
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-2"));

        assertThat(vocabularyService.findById(vocabularyOfUser1.getId())).isPresent();
    }

    @Test
    @DisplayName("없는 단어장 항목 변경·삭제는 404-1")
    @WithUserDetails("user1")
    void t16() throws Exception {
        mvc
                .perform(
                        patch("/api/v1/vocabularies/999999")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"isMemorized": true}
                                        """)
                )
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));

        mvc
                .perform(delete("/api/v1/vocabularies/999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void t17() throws Exception {
        mvc
                .perform(get("/api/v1/vocabularies"))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }

    @Test
    @DisplayName("단어장 목록, 쿼리 파라미터 타입이 틀리면 400-1")
    @WithUserDetails("user1")
    void t18() throws Exception {
        mvc
                .perform(get("/api/v1/vocabularies?page=abc"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value(startsWith("page-TypeMismatch-")));

        mvc
                .perform(get("/api/v1/vocabularies?isMemorized=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value(startsWith("isMemorized-TypeMismatch-")));
    }

    private ResultActions getSavedWordIds(String query) throws Exception {
        return mvc
                .perform(get("/api/v1/vocabularies/saved-word-ids" + query))
                .andDo(print());
    }

    @Test
    @DisplayName("저장한 단어 ID, 주어진 단어 중 내 단어장에 있는 것만 돌려준다")
    @WithUserDetails("user1")
    void t19() throws Exception {
        saveSampleVocabularies();

        getSavedWordIds("?wordIds=%d,%d,%d".formatted(apple.getId(), train.getId(), fruit.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@ == %d)]".formatted(apple.getId())).exists())
                .andExpect(jsonPath("$.data[?(@ == %d)]".formatted(fruit.getId())).exists());
    }

    @Test
    @DisplayName("저장한 단어 ID, 다른 회원이 저장한 단어는 포함하지 않는다")
    @WithUserDetails("user2")
    void t20() throws Exception {
        saveSampleVocabularies();

        // user2는 사과만 저장했다. 과일·일기는 user1만 저장한 단어다.
        getSavedWordIds("?wordIds=%d,%d,%d".formatted(apple.getId(), fruit.getId(), diary.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0]").value(apple.getId()));
    }

    @Test
    @DisplayName("저장한 단어 ID, wordIds가 없거나 비어 있으면 빈 목록")
    @WithUserDetails("user1")
    void t21() throws Exception {
        saveSampleVocabularies();

        getSavedWordIds("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        getSavedWordIds("?wordIds=")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("저장한 단어 ID, 로그인하지 않으면 401")
    void t22() throws Exception {
        getSavedWordIds("?wordIds=%d".formatted(apple.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));
    }

    @Test
    @DisplayName("저장한 단어 ID, 한 번에 200개를 넘게 물으면 400-1")
    @WithUserDetails("user1")
    void t23() throws Exception {
        String wordIds = String.join(",", java.util.stream.LongStream.rangeClosed(1, 201).mapToObj(String::valueOf).toList());

        getSavedWordIds("?wordIds=" + wordIds)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }
}
