package com.back.domain.wallet.payment.controller;

import com.back.domain.member.member.entity.Member;
import com.back.domain.wallet.payment.entity.ChargePackage;
import com.back.domain.wallet.payment.entity.Payment;
import com.back.domain.wallet.payment.service.PaymentService;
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
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 충전 API의 요청 검사와 응답 모양 테스트. 충전 처리 자체는 PaymentServiceTest에서 확인한다. */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
class ApiV1PaymentControllerTest {
    @Autowired
    MockMvc mvc;
    @MockitoBean
    PaymentService paymentService;

    @Test
    @DisplayName("주문을 만들면 201-1과 주문 번호, 금액, 코인을 응답한다")
    @WithUserDetails("user1")
    void create() throws Exception {
        Payment payment = new Payment(null, ChargePackage.KRW_5000);
        given(paymentService.createOrder(any(Member.class), eq(ChargePackage.KRW_5000))).willReturn(payment);

        request("/api/v1/payments", "{\"chargePackage\": \"KRW_5000\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderId").value(payment.getOrderId()))
                .andExpect(jsonPath("$.data.amountKrw").value(5000))
                .andExpect(jsonPath("$.data.coins").value(500))
                .andExpect(jsonPath("$.data.status").value("READY"));
    }

    @Test
    @DisplayName("승인하면 200-1과 완료된 주문을 응답한다")
    @WithUserDetails("user1")
    void confirm() throws Exception {
        Payment payment = new Payment(null, ChargePackage.KRW_1000);
        payment.complete("key");
        given(paymentService.confirm(any(Member.class), eq("order"), eq("key"), eq(1000L))).willReturn(payment);

        request("/api/v1/payments/confirm", "{\"paymentKey\": \"key\", \"orderId\": \"order\", \"amount\": 1000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.data.status").value("DONE"));
    }

    @Test
    @DisplayName("없는 충전 상품이거나 값이 빠지면 400-1이다")
    @WithUserDetails("user1")
    void invalidRequest() throws Exception {
        for (String body : new String[]{"{}", "{\"chargePackage\": \"KRW_1\"}"})
            request("/api/v1/payments", body)
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));
        for (String body : new String[]{
                "{\"orderId\": \"order\", \"amount\": 1000}",
                "{\"paymentKey\": \"key\", \"amount\": 1000}",
                "{\"paymentKey\": \"key\", \"orderId\": \"order\"}"
        })
            request("/api/v1/payments/confirm", body)
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));

        verifyNoInteractions(paymentService);
    }

    @Test
    @DisplayName("로그인하지 않으면 주문도 승인도 할 수 없다 (401)")
    void needsLogin() throws Exception {
        request("/api/v1/payments", "{\"chargePackage\": \"KRW_1000\"}").andExpect(status().isUnauthorized());
        request("/api/v1/payments/confirm", "{}").andExpect(status().isUnauthorized());
    }

    private ResultActions request(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
