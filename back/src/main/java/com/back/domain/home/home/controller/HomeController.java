package com.back.domain.home.home.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.http.MediaType.TEXT_HTML_VALUE;

@RestController
@Tag(name = "HomeController", description = "홈 컨트롤러")
public class HomeController {
    // 서버의 호스트 이름·IP는 공개 주소에서 누구나 볼 수 있으므로 보여 주지 않는다.
    @GetMapping(produces = TEXT_HTML_VALUE)
    @Operation(summary = "메인 페이지")
    public String main() {
        return """
                <h1>API 서버</h1>
                <div>
                    <a href="/swagger-ui/index.html">API 문서로 이동</a>
                </div>
                """;
    }
}
