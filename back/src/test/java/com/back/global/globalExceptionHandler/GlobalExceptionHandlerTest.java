package com.back.global.globalExceptionHandler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import(GlobalExceptionHandlerTest.TestController.class)
public class GlobalExceptionHandlerTest {
    @Autowired
    private MockMvc mvc;

    // 테스트 클래스 안의 클래스는 컴포넌트 스캔에서 빠지므로, 이 테스트에서만 @Import로 등록된다.
    @RestController
    static class TestController {
        @GetMapping("/api/v1/test-only/required-param")
        public String requiredParam(@RequestParam String kw) {
            return kw;
        }

        @GetMapping("/api/v1/test-only/boom")
        public String boom() {
            throw new IllegalStateException("내부 정보가 담긴 메시지");
        }

        @GetMapping("/api/v1/test-only/denied")
        public String denied() {
            throw new AccessDeniedException("권한 없음");
        }
    }

    @Test
    @DisplayName("필수 쿼리 파라미터가 없으면 400-1")
    @WithUserDetails("user1")
    void missingRequestParam() throws Exception {
        mvc.perform(get("/api/v1/test-only/required-param"))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"))
                .andExpect(jsonPath("$.msg").value("kw-NotBlank-필수 값입니다."));
    }

    @Test
    @DisplayName("지원하지 않는 HTTP 메서드면 405-1")
    void methodNotSupported() throws Exception {
        mvc.perform(put("/api/v1/members/login"))
                .andDo(print())
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.resultCode").value("405-1"))
                .andExpect(jsonPath("$.msg").value("지원하지 않는 요청 방식입니다."));
    }

    @Test
    @DisplayName("없는 API 경로면 404-2")
    @WithUserDetails("user1")
    void noResource() throws Exception {
        mvc.perform(get("/api/v1/no-such-path"))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-2"))
                .andExpect(jsonPath("$.msg").value("요청한 경로가 없습니다."));
    }

    @Test
    @DisplayName("처리하지 못한 예외는 500-1, 내부 메시지는 응답에 넣지 않는다")
    @WithUserDetails("user1")
    void unexpected() throws Exception {
        mvc.perform(get("/api/v1/test-only/boom"))
                .andDo(print())
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.resultCode").value("500-1"))
                .andExpect(jsonPath("$.msg").value("서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요."))
                .andExpect(content().string(not(containsString("내부 정보"))));
    }

    @Test
    @DisplayName("지원하지 않는 Content-Type이면 상태 코드를 살려 415-1")
    void mediaTypeNotSupported() throws Exception {
        mvc.perform(
                        post("/api/v1/members")
                                .contentType(MediaType.TEXT_PLAIN)
                                .content("username=usernew")
                )
                .andDo(print())
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.resultCode").value("415-1"))
                .andExpect(jsonPath("$.msg").value("요청을 처리할 수 없습니다."));
    }

    @Test
    @DisplayName("컨트롤러 안에서 던진 권한 예외는 500-1이 아니라 403-1")
    @WithUserDetails("user1")
    void accessDenied() throws Exception {
        mvc.perform(get("/api/v1/test-only/denied"))
                .andDo(print())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-1"))
                .andExpect(jsonPath("$.msg").value("권한이 없습니다."));
    }
}
