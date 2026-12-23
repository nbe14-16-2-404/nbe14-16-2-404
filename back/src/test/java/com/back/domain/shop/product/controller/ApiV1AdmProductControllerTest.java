package com.back.domain.shop.product.controller;

import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.product.repository.ProductRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ApiV1AdmProductControllerTest {
    static final String BODY = "{\"code\": \"NAME_COLOR\", \"name\": \"닉네임 색\", \"price\": 100}";

    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    MemberService memberService;
    @Autowired
    ProductRepository productRepository;

    ResultActions register(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    ResultActions registerPlatformProduct(String body) throws Exception {
        return register("/api/v1/adm/products", body);
    }

    @Test
    @DisplayName("운영자가 플랫폼 상품을 등록하면 201-1과 상품 ID를 받고, 게임에 속하지 않은 상품으로 저장된다")
    @WithUserDetails("admin")
    void register() throws Exception {
        registerPlatformProduct(BODY)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data").isNumber());

        Product product = productRepository.findByGameAppIdAndCode(Product.PLATFORM_GAME_APP_ID, "NAME_COLOR").get();
        assertThat(product.getName()).isEqualTo("닉네임 색");
        assertThat(product.getPrice()).isEqualTo(100);
        assertThat(product.isPlatformProduct()).isTrue();
    }

    @Test
    @DisplayName("운영자가 아니면 플랫폼 상품을 등록할 수 없다 (403-1)")
    @WithUserDetails("user1")
    void onlyAdmin() throws Exception {
        registerPlatformProduct(BODY)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-1"));

        assertThat(productRepository.existsByGameAppIdAndCode(Product.PLATFORM_GAME_APP_ID, "NAME_COLOR")).isFalse();
    }

    @Test
    @DisplayName("가격이 1코인보다 작으면 400-1")
    @WithUserDetails("admin")
    void invalidPrice() throws Exception {
        registerPlatformProduct("{\"code\": \"NAME_COLOR\", \"name\": \"닉네임 색\", \"price\": 0}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("같은 코드의 플랫폼 상품을 두 번 등록할 수 없다 (409-6)")
    @WithUserDetails("admin")
    void duplicateCode() throws Exception {
        registerPlatformProduct(BODY).andExpect(status().isCreated());

        registerPlatformProduct(BODY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.resultCode").value("409-6"));
    }

    @Test
    @DisplayName("플랫폼 상품과 게임 상품은 코드가 같아도 된다")
    @WithUserDetails("admin")
    void sameCodeAsGameProduct() throws Exception {
        long gameId = gameAppService.create(
                memberService.findByUsername("admin").get(), "운영자 게임", "", Place.template("3d")).getId();

        registerPlatformProduct(BODY).andExpect(status().isCreated());
        register("/api/v1/game-apps/" + gameId + "/products", BODY).andExpect(status().isCreated());

        assertThat(productRepository.existsByGameAppIdAndCode(gameId, "NAME_COLOR")).isTrue();
    }
}
