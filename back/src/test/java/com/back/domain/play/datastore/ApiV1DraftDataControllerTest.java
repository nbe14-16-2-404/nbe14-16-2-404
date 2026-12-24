package com.back.domain.play.datastore;

import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 방이 열려 있을 때는 DataStoreServiceTest에서 본다.
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ApiV1DraftDataControllerTest {
    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    MemberService memberService;
    @Autowired
    DataStoreEntryRepository repository;

    long gameId;
    String url;

    @BeforeEach
    void setUp() {
        gameId = gameAppService.create(memberService.findByUsername("user1").get(), "게임", "", Place.template("3d")).getId();
        url = "/api/v1/game-apps/" + gameId + "/draft/datastore";
        repository.saveAll(List.of(
                new DataStoreEntry(gameId, DataStoreScope.DRAFT, "b", "{\"stage\":2}"),
                new DataStoreEntry(gameId, DataStoreScope.DRAFT, "a", "1"),
                new DataStoreEntry(gameId, DataStoreScope.LIVE, "a", "99"),
                new DataStoreEntry(gameId + 1, DataStoreScope.DRAFT, "a", "77")));
    }

    @Test
    @DisplayName("테스트 플레이의 저장값만 키 순서로 보이고, 비워도 공개 게임과 다른 게임의 값은 남는다")
    @WithUserDetails("user1")
    void listAndClear() throws Exception {
        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].key").value("a"))
                .andExpect(jsonPath("$.data[0].valueJson").value("1"))
                .andExpect(jsonPath("$.data[1].valueJson").value("{\"stage\":2}"));

        mvc.perform(delete(url)).andExpect(status().isOk());

        mvc.perform(get(url)).andExpect(jsonPath("$.data", hasSize(0)));
        assertThat(repository.findByGameAppIdAndScope(gameId, DataStoreScope.LIVE)).hasSize(1);
        assertThat(repository.findByGameAppIdAndScope(gameId + 1, DataStoreScope.DRAFT)).hasSize(1);
    }

    @Test
    @DisplayName("긴 값은 앞부분만 주고 전체 글자 수를 알려 준다. 이모지 가운데를 자르지 않는다")
    @WithUserDetails("user1")
    void cutsLongValue() throws Exception {
        String fits = "가".repeat(DraftDataDto.MAX_SHOWN_CHARS);
        String emojiAtCut = "가".repeat(DraftDataDto.MAX_SHOWN_CHARS - 1) + "😀끝";
        repository.save(new DataStoreEntry(gameId, DataStoreScope.DRAFT, "c", fits));
        repository.save(new DataStoreEntry(gameId, DataStoreScope.DRAFT, "d", emojiAtCut));

        mvc.perform(get(url))
                .andExpect(jsonPath("$.data[0].length").value(1))
                .andExpect(jsonPath("$.data[2].valueJson").value(fits))
                .andExpect(jsonPath("$.data[2].length").value(200))
                .andExpect(jsonPath("$.data[3].valueJson").value("가".repeat(199)))
                .andExpect(jsonPath("$.data[3].length").value(202));
    }

    @Test
    @DisplayName("주인이 아니면 보거나 비울 수 없다 (403-3)")
    @WithUserDetails("user2")
    void ownerOnly() throws Exception {
        mvc.perform(get(url)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-3"));
        mvc.perform(delete(url)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-3"));
        assertThat(repository.findByGameAppIdAndScope(gameId, DataStoreScope.DRAFT)).hasSize(2);
    }

    @Test
    @DisplayName("없는 게임이면 404-1")
    @WithUserDetails("user1")
    void gameNotFound() throws Exception {
        String missing = "/api/v1/game-apps/" + Long.MAX_VALUE + "/draft/datastore";
        mvc.perform(get(missing)).andExpect(status().isNotFound()).andExpect(jsonPath("$.resultCode").value("404-1"));
        mvc.perform(delete(missing)).andExpect(status().isNotFound()).andExpect(jsonPath("$.resultCode").value("404-1"));
    }

    @Test
    @DisplayName("로그인하지 않으면 보거나 비울 수 없다 (401)")
    void anonymous() throws Exception {
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(delete(url)).andExpect(status().isUnauthorized());
    }
}
