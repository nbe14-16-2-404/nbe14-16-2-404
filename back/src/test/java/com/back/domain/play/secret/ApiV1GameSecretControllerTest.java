package com.back.domain.play.secret;

import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.repository.GameAppRepository;
import com.back.domain.play.game.service.GameAppService;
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
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 테스트 전용 암호화 키 (0 32바이트). 실제 환경에서는 쓰지 않는다.
@SpringBootTest(properties = "CUSTOM__PLAY__SECRET_ENCRYPTION_KEY=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ApiV1GameSecretControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameSecretService gameSecretService;
    @Autowired
    GameSecretRepository gameSecretRepository;
    @Autowired
    GameAppRepository gameAppRepository;
    @Autowired
    MemberService memberService;

    long gameId;
    String url;

    @BeforeEach
    void setUp() {
        gameId = gameAppService.create(memberService.findByUsername("user1").get(), "게임", "", Place.template("3d")).getId();
        url = "/api/v1/game-apps/" + gameId + "/secrets";
    }

    @Test
    @DisplayName("등록·변경·삭제: 응답에는 이름만, DB에는 암호문만 있다")
    @WithUserDetails("user1")
    void putAndDelete() throws Exception {
        mvc.perform(put(url + "/STDICT_KEY").contentType(MediaType.APPLICATION_JSON).content("{\"value\": \"plain-value\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("STDICT_KEY"))
                .andExpect(jsonPath("$.data[0].usable").value(true))
                .andExpect(content().string(not(containsString("plain-value"))));

        assertThat(gameSecretRepository.findByGameAppIdAndName(gameId, "STDICT_KEY").get().getEncryptedValue())
                .doesNotContain("plain-value");
        assertThat(gameSecretService.decryptAll(gameId)).containsEntry("STDICT_KEY", "plain-value");

        mvc.perform(put(url + "/STDICT_KEY").contentType(MediaType.APPLICATION_JSON).content("{\"value\": \"" + "가".repeat(500) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        gameSecretRepository.flush();
        assertThat(gameSecretService.decryptAll(gameId)).containsEntry("STDICT_KEY", "가".repeat(500));

        mvc.perform(delete(url + "/STDICT_KEY")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete(url + "/STDICT_KEY")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("서버가 풀 수 없는 비밀키는 usable이 false이고, 값을 다시 등록하면 true가 된다")
    @WithUserDetails("user1")
    void unusable() throws Exception {
        String oldEncrypted = GameSecretDecryptTest.OLD_KEY.encrypt("old-value", gameId + ":OLD_KEY");
        gameSecretRepository.save(new GameSecret(gameAppRepository.findById(gameId).get(), "OLD_KEY", oldEncrypted));

        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("OLD_KEY"))
                .andExpect(jsonPath("$.data[0].usable").value(false))
                .andExpect(content().string(not(containsString(oldEncrypted))));

        mvc.perform(put(url + "/OLD_KEY").contentType(MediaType.APPLICATION_JSON).content("{\"value\": \"new-value\"}"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].usable").value(true));
    }

    @Test
    @DisplayName("이름 형식이 틀리면 400-1")
    @WithUserDetails("user1")
    void invalidName() throws Exception {
        mvc.perform(put(url + "/lower-case").contentType(MediaType.APPLICATION_JSON).content("{\"value\": \"v\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("주인이 아니면 이름도 볼 수 없다 (403-3)")
    @WithUserDetails("user2")
    void onlyOwner() throws Exception {
        mvc.perform(get(url)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-3"));
        mvc.perform(put(url + "/A").contentType(MediaType.APPLICATION_JSON).content("{\"value\": \"v\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete(url + "/A")).andExpect(status().isForbidden());
    }
}
