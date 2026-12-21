package com.back.domain.word.word.controller;

import com.back.domain.word.word.entity.Word;
import com.back.domain.word.word.repository.WordRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 단어 검색 API(GET /api/v1/words?kw=)를 확인한다.
 * 테스트 프로필에서는 사전 API 키가 비어 있어 가짜 사전(FakeDictionaryService)이 쓰인다.
 * 가짜 사전에는 "사과", "과자", "나무" 등이 있고 "과일", "포도"는 없다.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional // 테스트가 끝나면 롤백해서 저장한 단어가 다른 테스트에 남지 않게 한다
public class ApiV1WordControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private WordRepository wordRepository;

    /**
     * DB에 단어를 직접 넣는다. 대전에서 이미 나온 단어가 저장돼 있는 상황을 만든다.
     */
    private Word createWord(String name) {
        return wordRepository.save(new Word("TEST-" + name, name, name + "의 뜻풀이.", "명사"));
    }

    /**
     * 검색어로 검색한다. 검색어는 주소에 직접 붙이지 않고 param()으로 넘긴다.
     * 주소 문자열에 "%"나 공백을 넣으면 MockMvc가 다시 바꿔서(인코딩) 의도와 다른 값이 간다.
     */
    private ResultActions search(String kw) throws Exception {
        return search(kw, null, null);
    }

    /**
     * 검색어와 쪽 정보를 함께 넘긴다. null인 값은 파라미터를 아예 보내지 않는다.
     */
    private ResultActions search(String kw, String page, String pageSize) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/v1/words");

        if (kw != null) request.param("kw", kw);
        if (page != null) request.param("page", page);
        if (pageSize != null) request.param("pageSize", pageSize);

        return mvc
                .perform(request)
                .andDo(print());
    }

    @Test
    @DisplayName("단어 검색, 검색어가 이름에 들어 있는 단어를 짧은 이름·가나다순으로 돌려준다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        createWord("포도나무");
        createWord("청포도");
        Word grape = createWord("포도");
        createWord("과일");

        search("포도")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("단어 검색 결과입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(3))
                // 검색어와 똑같은 단어가 맨 앞에 온다.
                .andExpect(jsonPath("$.data.content[0].id").value(grape.getId()))
                .andExpect(jsonPath("$.data.content[0].name").value("포도"))
                .andExpect(jsonPath("$.data.content[0].meaning").value("포도의 뜻풀이."))
                .andExpect(jsonPath("$.data.content[0].partOfSpeech").value("명사"))
                .andExpect(jsonPath("$.data.content[1].name").value("청포도"))
                .andExpect(jsonPath("$.data.content[2].name").value("포도나무"))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(20))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3));
    }

    @Test
    @DisplayName("단어 검색, DB에 없는 단어도 사전에 있으면 저장하고 돌려준다")
    @WithUserDetails("user1")
    void t2() throws Exception {
        assertThat(wordRepository.findFirstByNameOrderByIdAsc("사과")).isEmpty();

        search("사과")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].name").value("사과"))
                .andExpect(jsonPath("$.data.content[0].meaning").value("사과나무의 열매."));

        // 저장돼 있어야 응답의 id로 단어장에 추가할 수 있다.
        assertThat(wordRepository.findFirstByNameOrderByIdAsc("사과")).isPresent();
    }

    @Test
    @DisplayName("단어 검색, 같은 단어를 다시 찾아도 한 번만 저장된다")
    @WithUserDetails("user1")
    void t3() throws Exception {
        search("사과").andExpect(status().isOk());
        search("사과")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageable.totalElements").value(1));

        assertThat(wordRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("단어 검색, DB에도 사전에도 없으면 빈 목록")
    @WithUserDetails("user1")
    void t4() throws Exception {
        search("없는단어")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(0));

        assertThat(wordRepository.count()).isZero();
    }

    @Test
    @DisplayName("단어 검색, 한 글자 검색어는 DB에서만 찾는다")
    @WithUserDetails("user1")
    void t5() throws Exception {
        createWord("과일");

        // 가짜 사전에는 "사과", "과자"가 있지만 검색어 "과"와 똑같은 단어가 아니므로 가져오지 않는다.
        search("과")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].name").value("과일"));
    }

    @Test
    @DisplayName("단어 검색, 한글이 아닌 검색어는 빈 목록 (%와 _가 모든 단어와 일치하지 않는다)")
    @WithUserDetails("user1")
    void t6() throws Exception {
        createWord("과일");

        for (String kw : new String[]{"%", "_", "apple", "ㄱ", "과 일"}) {
            search(kw)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content.length()").value(0))
                    .andExpect(jsonPath("$.data.pageable.totalElements").value(0));
        }
    }

    @Test
    @DisplayName("단어 검색, 검색어 앞뒤 공백은 지우고 찾는다")
    @WithUserDetails("user1")
    void t7() throws Exception {
        search(" 사과 ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].name").value("사과"));
    }

    @Test
    @DisplayName("단어 검색, 페이징")
    @WithUserDetails("user1")
    void t8() throws Exception {
        createWord("포도");
        createWord("청포도");
        createWord("포도나무");

        search("포도", "2", "2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].name").value("포도나무"))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(2))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));
    }

    @Test
    @DisplayName("단어 검색, kw가 없거나 비었거나 너무 길면 400-1")
    @WithUserDetails("user1")
    void t9() throws Exception {
        search(null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value(startsWith("kw-")));

        search("")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        search(" ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        search("가".repeat(21))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("단어 검색, page(1~1000)·pageSize(1~100)가 범위를 벗어나면 400-1")
    @WithUserDetails("user1")
    void t10() throws Exception {
        search("사과", "0", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        search("사과", null, "0")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        search("사과", null, "101")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        // page 상한이 없으면 이 값은 건너뛸 개수가 int 범위를 넘어 500으로 끝났다.
        search("과", "21474838", "100")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        search("과", "1001", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        // 상한 바로 아래는 정상이다. 결과가 없는 쪽이라 빈 목록이 나온다.
        search("과", "1000", "100")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    @DisplayName("단어 검색, 로그인하지 않으면 401-1")
    void t11() throws Exception {
        search("사과")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"));

        // 거절된 요청은 사전을 부르지도, 단어를 저장하지도 않는다.
        assertThat(wordRepository.count()).isZero();
    }
}
