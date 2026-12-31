package com.back.domain.play.scripterror;

import com.jayway.jsonpath.JsonPath;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import com.back.domain.play.script.ServerScript;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 방에서 난 오류가 여기까지 오는지는 PlaySocketScriptTest에서 본다.
// flush는 이 스레드에서 직접 부르므로 저장한 것이 테스트와 함께 되돌려진다.
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ApiV1ScriptErrorControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    MemberService memberService;
    @Autowired
    ScriptErrorService scriptErrorService;

    long gameId;
    String url;

    @BeforeEach
    void setUp() {
        gameId = gameAppService.create(memberService.findByUsername("user1").get(), "게임", "", Place.template("3d")).getId();
        url = "/api/v1/game-apps/" + gameId + "/script-errors";
        // 시계가 촘촘하지 않은 PC에서는 연달아 난 오류의 시각이 같다. 그래도 순서가 맞는지 모든 테스트에서 본다
        ReflectionTestUtils.setField(scriptErrorService, "clock", Clock.fixed(Instant.now(), ZoneId.systemDefault()));
    }

    @AfterEach
    void restoreClock() {
        ReflectionTestUtils.setField(scriptErrorService, "clock", Clock.systemDefaultZone());
    }

    @Test
    @DisplayName("같은 버전의 같은 오류는 횟수로 묶고, 최근에 난 것부터 보여 준다. 비우면 저장 전인 것까지 사라진다")
    @WithUserDetails("user1")
    void groupAndClear() throws Exception {
        scriptErrorService.record(gameId, 1, "a (server.js:1)");
        scriptErrorService.record(gameId, 1, "a (server.js:1)");
        scriptErrorService.record(gameId, 2, "a (server.js:1)");
        scriptErrorService.flush();
        scriptErrorService.record(gameId, 1, "a (server.js:1)");
        scriptErrorService.flush();

        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].version").value(1))
                .andExpect(jsonPath("$.data[0].message").value("a (server.js:1)"))
                .andExpect(jsonPath("$.data[0].count").value(3))
                .andExpect(jsonPath("$.data[0].lastAt").exists())
                .andExpect(jsonPath("$.data[1].version").value(2))
                .andExpect(jsonPath("$.data[1].count").value(1));

        scriptErrorService.record(gameId, 1, "아직 저장 전");
        mvc.perform(delete(url)).andExpect(status().isOk());
        scriptErrorService.flush();
        mvc.perform(get(url)).andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    @DisplayName("오류 종류가 20개를 넘으면 오래전에 난 것부터 지운다. 저장할 수 없는 글자와 긴 글도 저장된다")
    @WithUserDetails("user1")
    void limit() throws Exception {
        for (int i = 0; i < ScriptErrorService.MAX_PER_GAME + 5; i++) {
            scriptErrorService.record(gameId, 1, "오류 (server.js:" + i + ")");
            scriptErrorService.flush();
        }
        scriptErrorService.record(gameId, 1, "\0\uD83D" + "가".repeat(1000) + " (server.js:99)");
        scriptErrorService.flush();

        mvc.perform(get(url))
                .andExpect(jsonPath("$.data", hasSize(ScriptErrorService.MAX_PER_GAME)))
                .andExpect(jsonPath("$.data[0].message").value("??" + "가".repeat(482) + "… (server.js:99)"))
                .andExpect(jsonPath("$.data[1].message").value("오류 (server.js:24)"))
                .andExpect(jsonPath("$.data[19].message").value("오류 (server.js:6)"));
    }

    @Test
    @DisplayName("같은 위치에서 내용이 매번 다른 오류가 쏟아져도 3종류로 묶어, 다른 오류를 밀어내지 않는다")
    @WithUserDetails("user1")
    void floodFromOneLocation() throws Exception {
        scriptErrorService.record(gameId, 1, "드문 오류 (server.js:3)");
        scriptErrorService.flush();
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 40; i++) scriptErrorService.record(gameId, 1, "점수 " + round + "-" + i + " (server.js:9)");
            scriptErrorService.flush();
        }

        mvc.perform(get(url))
                .andExpect(jsonPath("$.data", hasSize(1 + ScriptErrorService.MAX_PER_LOCATION)))
                .andExpect(jsonPath("$.data[3].message").value("드문 오류 (server.js:3)"))
                // 묶어도 횟수는 빠지지 않는다
                .andExpect(result -> assertThat(JsonPath.<List<Integer>>read(result.getResponse().getContentAsString(), "$.data[*].count")
                        .stream().mapToInt(Integer::intValue).sum()).isEqualTo(81));
    }

    @Test
    @DisplayName("같은 위치의 여러 오류를 한 줄로 묶어도, 그 줄의 마지막 시각은 가장 늦게 난 오류의 시각이라 목록에서 뒤로 밀리지 않는다")
    @WithUserDetails("user1")
    void mergedLastAt() throws Exception {
        for (int i = 0; i < ScriptErrorService.MAX_PER_LOCATION; i++) scriptErrorService.record(gameId, 1, "점수 " + i + " (server.js:9)");
        scriptErrorService.flush();
        // 같은 위치의 새 오류 두 종류는 저장된 줄 하나("점수 2")에 묶인다. 먼저 기록된 "새 점수 A"가 맨 마지막에 한 번 더 난다
        scriptErrorService.record(gameId, 1, "새 점수 A (server.js:9)");
        scriptErrorService.record(gameId, 1, "새 점수 B (server.js:9)");
        scriptErrorService.record(gameId, 1, "다른 오류 (server.js:5)");
        scriptErrorService.record(gameId, 1, "새 점수 A (server.js:9)");
        scriptErrorService.flush();

        mvc.perform(get(url))
                .andExpect(jsonPath("$.data", hasSize(ScriptErrorService.MAX_PER_LOCATION + 1)))
                .andExpect(jsonPath("$.data[0].message").value("점수 2 (server.js:9)"))
                .andExpect(jsonPath("$.data[0].count").value(4))
                .andExpect(jsonPath("$.data[1].message").value("다른 오류 (server.js:5)"));
    }

    @Test
    @DisplayName("스크립트가 멈췄다는 오류는 위치 없는 오류와 묶이거나, 한꺼번에 난 다른 오류에 밀려 버려지지 않는다")
    @WithUserDetails("user1")
    void stopReason() throws Exception {
        String stop = ServerScript.STOP_REASONS.iterator().next();
        for (int i = 0; i < 5; i++) scriptErrorService.record(gameId, 1, "점수 " + i);
        scriptErrorService.flush();
        // 저장하기 전에 종류가 가득 찬 때
        for (int i = 0; i < ScriptErrorService.MAX_PER_GAME; i++) scriptErrorService.record(gameId, 1, "오류 (server.js:" + i + ")");
        scriptErrorService.record(gameId, 1, stop);
        scriptErrorService.flush();

        mvc.perform(get(url))
                .andExpect(jsonPath("$.data", hasSize(ScriptErrorService.MAX_PER_GAME)))
                .andExpect(jsonPath("$.data[0].message").value(stop))
                .andExpect(jsonPath("$.data[0].count").value(1));
    }

    @Test
    @DisplayName("멈췄다는 오류가 먼저 있어도, 위치 없는 다른 오류의 횟수가 거기에 더해지지 않는다")
    @WithUserDetails("user1")
    void stopReasonIsNotMergeTarget() throws Exception {
        for (String stop : ServerScript.STOP_REASONS) scriptErrorService.record(gameId, 1, stop);
        for (int i = 0; i < 5; i++) scriptErrorService.record(gameId, 1, "점수 " + i);
        scriptErrorService.flush();

        for (String stop : ServerScript.STOP_REASONS)
            mvc.perform(get(url)).andExpect(jsonPath("$.data[?(@.message == '%s')].count", stop).value(1));
        mvc.perform(get(url)).andExpect(jsonPath("$.data", hasSize(ServerScript.STOP_REASONS.size() + ScriptErrorService.MAX_PER_LOCATION)));
    }

    @Test
    @DisplayName("주인이 아니면 보거나 비울 수 없다")
    @WithUserDetails("user2")
    void ownerOnly() throws Exception {
        mvc.perform(get(url)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-3"));
        mvc.perform(delete(url)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-3"));
        mvc.perform(get("/api/v1/game-apps/999999/script-errors")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("로그인하지 않으면 볼 수 없다")
    void anonymous() throws Exception {
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }
}
