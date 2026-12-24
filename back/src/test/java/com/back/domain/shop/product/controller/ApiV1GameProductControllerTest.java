package com.back.domain.shop.product.controller;

import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ApiV1GameProductControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    MemberService memberService;
    @Autowired
    ProductRepository productRepository;

    // user1이 만든 게임
    long gameId;

    @BeforeEach
    void setUp() {
        gameId = createGame("user1", "상품 테스트 게임");
    }

    long createGame(String username, String title) {
        return gameAppService.create(memberService.findByUsername(username).get(), title, "", Place.template("3d")).getId();
    }

    ResultActions register(long gameAppId, String body) throws Exception {
        return mvc.perform(post("/api/v1/game-apps/" + gameAppId + "/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    static String body(String code, String name, String price) {
        return "{\"code\": \"%s\", \"name\": \"%s\", \"price\": %s}".formatted(code, name, price);
    }

    @Test
    @DisplayName("게임 주인이 상품을 등록하면 201-1과 상품 ID를 받고, 그 게임의 상품으로 저장된다")
    @WithUserDetails("user1")
    void register() throws Exception {
        register(gameId, body("CHECKPOINT", " 체크포인트 이용권 ", "50"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data").isNumber());

        Product product = productRepository.findByGameAppIdAndCode(gameId, "CHECKPOINT").get();
        assertThat(product.getName()).isEqualTo("체크포인트 이용권");
        assertThat(product.getPrice()).isEqualTo(50);
        assertThat(product.isPlatformProduct()).isFalse();
    }

    @Test
    @DisplayName("주인은 자기 게임에 등록한 상품만 등록한 순서로 보고, 남의 게임 상품 목록은 볼 수 없다 (403-3)")
    @WithUserDetails("user1")
    void list() throws Exception {
        long otherGameId = createGame("user1", "다른 게임");
        register(gameId, body("SECOND_LIFE", "부활권", "30"));
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", "50"));
        register(otherGameId, body("OTHER", "다른 게임 상품", "10"));

        mvc.perform(get("/api/v1/game-apps/" + gameId + "/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].code").value("SECOND_LIFE"))
                .andExpect(jsonPath("$.data[1].code").value("CHECKPOINT"))
                .andExpect(jsonPath("$.data[1].name").value("체크포인트 이용권"))
                .andExpect(jsonPath("$.data[1].price").value(50));

        mvc.perform(get("/api/v1/game-apps/" + createGame("user2", "남의 게임") + "/products"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-3"));
    }

    @Test
    @DisplayName("로그인하지 않으면 상품 목록을 볼 수 없다 (401)")
    void listWithoutLogin() throws Exception {
        mvc.perform(get("/api/v1/game-apps/" + gameId + "/products"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("없는 게임의 상품 목록은 404-1")
    @WithUserDetails("user1")
    void listOfMissingGame() throws Exception {
        mvc.perform(get("/api/v1/game-apps/999999999/products"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("남의 게임에는 상품을 등록할 수 없다 (403-3)")
    @WithUserDetails("user2")
    void onlyOwner() throws Exception {
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", "50"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-3"));

        assertThat(productRepository.existsByGameAppIdAndCode(gameId, "CHECKPOINT")).isFalse();
    }

    @Test
    @DisplayName("운영자도 남의 게임에는 상품을 등록할 수 없다 (403-3)")
    @WithUserDetails("admin")
    void adminIsNotOwner() throws Exception {
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", "50"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-3"));
    }

    @Test
    @DisplayName("로그인하지 않으면 등록할 수 없다 (401)")
    void needsLogin() throws Exception {
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", "50"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("없는 게임이면 404-1")
    @WithUserDetails("user1")
    void gameNotFound() throws Exception {
        register(Long.MAX_VALUE, body("CHECKPOINT", "체크포인트 이용권", "50"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @ParameterizedTest(name = "가격 {0}")
    @DisplayName("가격은 1코인 이상 1,000,000코인 이하의 정수여야 한다 (400-1)")
    @ValueSource(strings = {"0", "-1", "1000001", "1.5", "1.0", "null", "\"abc\""})
    @WithUserDetails("user1")
    void invalidPrice(String price) throws Exception {
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", price))
                .andExpect(status().isBadRequest());

        assertThat(productRepository.existsByGameAppIdAndCode(gameId, "CHECKPOINT")).isFalse();
    }

    @ParameterizedTest(name = "가격 {0}")
    @DisplayName("가격의 양 끝값(1, 1,000,000)은 등록된다")
    @ValueSource(strings = {"1", "1000000"})
    @WithUserDetails("user1")
    void priceBounds(String price) throws Exception {
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", price)).andExpect(status().isCreated());
    }

    @ParameterizedTest(name = "코드 \"{0}\"")
    @DisplayName("코드는 대문자로 시작하고 대문자·숫자·_ 만 쓴다 (400-1)")
    @ValueSource(strings = {"", "checkpoint", "1UP", "CHECK POINT", "체크포인트", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
    @WithUserDetails("user1")
    void invalidCode(String code) throws Exception {
        register(gameId, body(code, "체크포인트 이용권", "50"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @ParameterizedTest(name = "이름 길이 {0}")
    @DisplayName("이름은 비어 있거나 50자를 넘을 수 없다 (400-1)")
    @ValueSource(ints = {0, 51})
    @WithUserDetails("user1")
    void invalidName(int length) throws Exception {
        register(gameId, body("CHECKPOINT", "가".repeat(length), "50"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("한 게임에 같은 코드를 두 번 등록할 수 없다 (409-6)")
    @WithUserDetails("user1")
    void duplicateCode() throws Exception {
        register(gameId, body("CHECKPOINT", "체크포인트 이용권", "50")).andExpect(status().isCreated());

        register(gameId, body("CHECKPOINT", "다른 이름", "10"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-6"));

        assertThat(productRepository.findByGameAppIdAndCode(gameId, "CHECKPOINT").get().getPrice()).isEqualTo(50);
    }

    @Test
    @DisplayName("다른 게임에는 같은 코드를 등록할 수 있다")
    @WithUserDetails("user1")
    void sameCodeInAnotherGame() throws Exception {
        long anotherGameId = createGame("user1", "상품 테스트 게임 2");

        register(gameId, body("CHECKPOINT", "체크포인트 이용권", "50")).andExpect(status().isCreated());
        register(anotherGameId, body("CHECKPOINT", "체크포인트 이용권", "30")).andExpect(status().isCreated());

        assertThat(productRepository.findByGameAppIdAndCode(anotherGameId, "CHECKPOINT").get().getPrice()).isEqualTo(30);
    }
}
