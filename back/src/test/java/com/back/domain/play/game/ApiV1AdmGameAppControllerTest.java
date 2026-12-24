package com.back.domain.play.game;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiV1AdmGameAppControllerTest {
    static final String URL = "/api/v1/adm/game-apps";

    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    MemberService memberService;

    Member owner;
    long publishedId;
    long draftId;

    @BeforeEach
    void setUp() {
        owner = memberService.findByUsername("user1").get();
        publishedId = gameAppService.create(owner, "공개 게임", "", Place.template("3d")).getId();
        gameAppService.publish(owner, publishedId);
        draftId = gameAppService.create(owner, "발행 전 게임", "", Place.template("3d")).getId();
    }

    static ResultMatcher contains(long id) {
        return jsonPath("$.data.content[?(@.id == %d)]".formatted(id)).isNotEmpty();
    }

    static ResultMatcher notContains(long id) {
        return jsonPath("$.data.content[?(@.id == %d)]".formatted(id)).isEmpty();
    }

    @Test
    @DisplayName("목록: 공개 중인 게임과 비공개 게임을 나눠 보여 주고, 발행 전 게임은 어디에도 없다")
    @WithUserDetails("admin")
    void list() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isOk()).andExpect(contains(publishedId)).andExpect(notContains(draftId));

        gameAppService.hide(publishedId);

        mvc.perform(get(URL)).andExpect(notContains(publishedId));
        mvc.perform(get(URL).param("hidden", "true"))
                .andExpect(status().isOk())
                .andExpect(contains(publishedId))
                .andExpect(notContains(draftId));
    }

    @Test
    @DisplayName("제작자가 공개를 내린 게임은 따로 보여 주고, 비공개로 바꾸면 비공개 목록에 발행 시각 없이 나온다")
    @WithUserDetails("admin")
    void unpublishedList() throws Exception {
        long publicId = gameAppService.create(owner, "계속 공개", "", Place.template("3d")).getId();
        gameAppService.publish(owner, publicId);
        gameAppService.unpublish(owner, publishedId);

        mvc.perform(get(URL)).andExpect(contains(publicId)).andExpect(notContains(publishedId));
        mvc.perform(get(URL + "/unpublished"))
                .andExpect(status().isOk())
                .andExpect(contains(publishedId))
                .andExpect(notContains(publicId))
                .andExpect(notContains(draftId));

        gameAppService.hide(publicId);
        mvc.perform(post(URL + "/" + publishedId + "/hide")).andExpect(status().isOk());

        mvc.perform(get(URL + "/unpublished")).andExpect(notContains(publishedId));
        mvc.perform(get(URL).param("hidden", "true"))
                .andExpect(contains(publishedId))
                .andExpect(jsonPath("$.data.content[?(@.id == %d)].publishedAt".formatted(publishedId)).value(Matchers.contains(Matchers.nullValue())))
                .andExpect(jsonPath("$.data.content[?(@.id == %d)].publishedAt".formatted(publicId)).value(Matchers.contains(Matchers.notNullValue())));
    }

    @Test
    @DisplayName("비공개 해제: 마지막 공개 버전이 다시 보이고, 주인이 다시 발행할 수 있다")
    @WithUserDetails("admin")
    void unhide() throws Exception {
        gameAppService.hide(publishedId);

        mvc.perform(post(URL + "/" + publishedId + "/unhide"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.data.publishedVersion").value(1));

        mvc.perform(get("/api/v1/game-apps/" + publishedId)).andExpect(status().isOk());
        gameAppService.publish(owner, publishedId);
    }

    @Test
    @DisplayName("비공개 해제: 제작자가 공개를 내려 둔 게임이었으면 저절로 공개되지 않고, 제작자가 다시 공개할 수 있다")
    @WithUserDetails("admin")
    void unhideUnpublished() throws Exception {
        gameAppService.unpublish(owner, publishedId);
        gameAppService.hide(publishedId);

        mvc.perform(post(URL + "/" + publishedId + "/unhide"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
        mvc.perform(get("/api/v1/game-apps/" + publishedId)).andExpect(status().isNotFound());

        gameAppService.republish(owner, publishedId);
        mvc.perform(get("/api/v1/game-apps/" + publishedId)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("비공개 중에 주인이 초안 제목을 고쳐도, 해제하면 마지막으로 공개한 제목이 보인다")
    @WithUserDetails("admin")
    void unhideKeepsPublishedInfo() throws Exception {
        gameAppService.hide(publishedId);
        gameAppService.saveDraft(owner, publishedId, "고친 제목", "", List.of(), Place.template("3d"), null);

        mvc.perform(post(URL + "/" + publishedId + "/unhide")).andExpect(jsonPath("$.data.title").value("공개 게임"));
        mvc.perform(get("/api/v1/game-apps/" + publishedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("공개 게임"));
    }

    @Test
    @DisplayName("발행한 적 없는 게임은 비공개로 바꿀 수 없고(400-1) 비공개 목록에도 없다. 비공개가 아닌 게임을 해제하면 그대로다")
    @WithUserDetails("admin")
    void hideDraft() throws Exception {
        mvc.perform(post(URL + "/" + draftId + "/hide"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
        mvc.perform(get(URL).param("hidden", "true")).andExpect(notContains(draftId));

        mvc.perform(post(URL + "/" + publishedId + "/unhide")).andExpect(jsonPath("$.data.status").value("PUBLISHED"));
    }

    @Test
    @DisplayName("없는 게임은 404-1, 잘못된 쪽 번호는 400-1")
    @WithUserDetails("admin")
    void invalid() throws Exception {
        mvc.perform(post(URL + "/999999/unhide"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.resultCode").value("404-1"));
        mvc.perform(get(URL).param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));
    }

    @Test
    @DisplayName("일반 회원은 게임 주인이어도 목록 조회, 비공개 처리, 비공개 해제를 할 수 없다 (403-1)")
    @WithUserDetails("user1")
    void requiresAdmin() throws Exception {
        for (String list : List.of("", "/unpublished"))
            mvc.perform(get(URL + list)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-1"));
        for (String action : List.of("/hide", "/unhide")) {
            mvc.perform(post(URL + "/" + publishedId + action))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.resultCode").value("403-1"));
        }
    }

    @Test
    @DisplayName("비로그인은 401-1")
    @WithAnonymousUser
    void requiresLogin() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.resultCode").value("401-1"));
    }
}
