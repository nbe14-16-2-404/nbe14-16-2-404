package com.back.domain.shop.purchase.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.shop.product.entity.Product;
import com.back.domain.shop.purchase.entity.Purchase;
import com.back.domain.shop.purchase.service.PurchaseService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 구매 API의 요청 검사와 응답 모양 테스트. 구매 처리 자체는 PurchaseServiceTest에서 확인한다. */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class ApiV1PurchaseControllerTest {
    @Autowired
    MockMvc mvc;
    @MockitoBean
    PurchaseService purchaseService;

    @Test
    @DisplayName("구매하면 201-1과 구매 가격을 응답한다")
    @WithUserDetails("user1")
    void purchase() throws Exception {
        Product product = Product.ofPlatform("ITEM", "상품", 50);
        given(purchaseService.purchase(any(Member.class), eq(7L), eq("key")))
                .willReturn(new Purchase(null, product, "key"));

        mvc.perform(post("/api/v1/purchases").header("Idempotency-Key", "key")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\": 7}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.resultCode").value("201-1"))
                .andExpect(jsonPath("$.data.price").value(50));
    }

    @Test
    @DisplayName("멱등성 키가 없거나 비었거나 너무 길면, 또는 상품 id가 없으면 400-1이다")
    @WithUserDetails("user1")
    void invalidRequest() throws Exception {
        mvc.perform(post("/api/v1/purchases")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\": 7}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));
        for (String key : new String[]{" ", "k".repeat(65)}) {
            mvc.perform(post("/api/v1/purchases").header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"productId\": 7}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));
        }
        mvc.perform(post("/api/v1/purchases").header("Idempotency-Key", "key")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));

        verifyNoInteractions(purchaseService);
    }

    @Test
    @DisplayName("로그인하지 않으면 살 수 없다 (401)")
    void needsLogin() throws Exception {
        mvc.perform(post("/api/v1/purchases").header("Idempotency-Key", "key")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"productId\": 7}"))
                .andExpect(status().isUnauthorized());
    }
}
