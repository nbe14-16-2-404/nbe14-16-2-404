package com.back.domain.play.report;

import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import com.back.domain.play.game.place.Place;
import com.back.domain.play.game.service.GameAppService;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hamcrest.Matchers;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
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

// 동시에 신고하는 경우는 GameReportConcurrencyTest에서 본다.
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ApiV1GameReportControllerTest {
    static final String ADM_URL = "/api/v1/adm/game-apps";

    @Autowired
    MockMvc mvc;
    @Autowired
    GameAppService gameAppService;
    @Autowired
    GameReportService gameReportService;
    @Autowired
    MemberService memberService;
    @Autowired
    EntityManager em;
    @Autowired
    EntityManagerFactory emf;

    Member owner;
    Member reporter;
    Member other;
    long gameId;

    @BeforeEach
    void setUp() {
        owner = memberService.findByUsername("user1").get();
        reporter = memberService.findByUsername("user2").get();
        other = memberService.findByUsername("user3").get();
        gameId = publish(owner, "신고 테스트");
    }

    long publish(Member owner, String title) {
        long id = gameAppService.create(owner, title, "", Place.template("3d")).getId();
        gameAppService.publish(owner, id);
        return id;
    }

    /** 실제 요청처럼 매번 DB에 쓰고 새로 읽게 한다. 테스트는 한 트랜잭션이라 그냥 두면 메모리에 남은 값을 본다. */
    void flush() {
        em.flush();
        em.clear();
    }

    void report(Member member, long gameId, GameReportReason reason, String detail) {
        gameReportService.report(member, gameId, reason, detail);
        flush();
    }

    ResultActions postReport(long gameId, String body) throws Exception {
        ResultActions result = mvc.perform(post("/api/v1/game-apps/" + gameId + "/reports")
                .contentType(MediaType.APPLICATION_JSON).content(body));
        flush();
        return result;
    }

    ResultActions getReports() throws Exception {
        return mvc.perform(get(ADM_URL + "/" + gameId + "/reports")).andExpect(status().isOk());
    }

    ResultActions resolve(String seenUntil) throws Exception {
        ResultActions result = mvc.perform(post(ADM_URL + "/" + gameId + "/reports/resolve")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"seenUntil\": \"%s\"}".formatted(seenUntil)))
                .andExpect(status().isOk());
        flush();
        return result;
    }

    String lastReportedAt() throws Exception {
        return JsonPath.read(getReports().andReturn().getResponse().getContentAsString(), "$.data.content[0].reportedAt");
    }

    @Test
    @DisplayName("신고하면 운영자에게 보이고, 다시 신고하면 한 건으로 세면서 이유와 내용이 바뀐다")
    @WithUserDetails(value = "admin")
    void reportAndEdit() throws Exception {
        postReport(gameId, "{\"reason\": \"SPAM\"}").andExpect(status().isOk()).andExpect(jsonPath("$.resultCode").value("200-1"));
        getReports()
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].reason").value("SPAM"))
                .andExpect(jsonPath("$.data.content[0].detail").value(""));

        postReport(gameId, "{\"reason\": \"OTHER\", \"detail\": \" <b>설명</b>\\u0000 \"}").andExpect(status().isOk());
        getReports()
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].reason").value("OTHER"))
                .andExpect(jsonPath("$.data.content[0].detail").value("<b>설명</b>"))
                .andExpect(jsonPath("$.data.content[0].reporterName").value(memberService.findByUsername("admin").get().getName()));
    }

    @Test
    @DisplayName("이유가 없거나 모르는 이유, 내용 없는 기타, 500자가 넘는 내용은 400-1")
    @WithUserDetails("user2")
    void invalidBody() throws Exception {
        for (String body : new String[]{
                "{}",
                "{\"reason\": \"NOPE\"}",
                "{\"reason\": \"OTHER\"}",
                "{\"reason\": \"OTHER\", \"detail\": \"  \"}",
                "{\"reason\": \"SPAM\", \"detail\": \"%s\"}".formatted("가".repeat(501))
        })
            postReport(gameId, body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.resultCode").value("400-1"));

        postReport(gameId, "{\"reason\": \"SPAM\", \"detail\": \"%s\"}".formatted("가".repeat(500))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("발행 전, 제작자가 내린, 비공개, 없는 게임은 404-1이고 자기 게임은 403-8")
    @WithUserDetails("user2")
    void notReportable() throws Exception {
        long draftId = gameAppService.create(owner, "발행 전", "", Place.template("3d")).getId();
        long unpublishedId = publish(owner, "내린 게임");
        gameAppService.unpublish(owner, unpublishedId);
        long hiddenId = publish(owner, "비공개 게임");
        gameAppService.hide(hiddenId);
        long myId = publish(reporter, "내 게임");

        for (long id : new long[]{draftId, unpublishedId, hiddenId, 999999})
            postReport(id, "{\"reason\": \"SPAM\"}").andExpect(status().isNotFound()).andExpect(jsonPath("$.resultCode").value("404-1"));
        postReport(myId, "{\"reason\": \"SPAM\"}").andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-8"));
    }

    @Test
    @DisplayName("신고된 게임을 게임마다 한 줄로 최근에 신고된 순으로 준다. 제작자가 공개를 내려도 남고, 게임이 늘어도 쿼리는 늘지 않는다")
    @WithUserDetails("admin")
    void reportedGames() throws Exception {
        long secondId = publish(other, "나중에 신고된 게임");
        long cleanId = publish(owner, "신고 없는 게임");
        report(reporter, gameId, GameReportReason.SPAM, null);
        report(other, gameId, GameReportReason.BROKEN, null);
        report(reporter, secondId, GameReportReason.PRIVACY, null);
        gameAppService.unpublish(owner, gameId);
        flush();

        Statistics statistics = emf.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        mvc.perform(get(ADM_URL + "/reported"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].game.id").value(Matchers.contains((int) secondId, (int) gameId)))
                .andExpect(jsonPath("$.data.content[*].reportCount").value(Matchers.contains(1, 2)))
                .andExpect(jsonPath("$.data.content[1].lastReportedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.content[1].game.ownerName").value(owner.getName()))
                .andExpect(jsonPath("$.data.content[1].game.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.content[?(@.game.id == %d)]".formatted(cleanId)).isEmpty());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
        statistics.setStatisticsEnabled(false);

        mvc.perform(get(ADM_URL + "/reported").param("page", "2").param("pageSize", "1"))
                .andExpect(jsonPath("$.data.content[*].game.id").value(Matchers.contains((int) gameId)))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(2));
    }

    @Test
    @DisplayName("처리됨은 운영자가 본 신고까지만 넘기고, 그 뒤에 들어오거나 고친 신고는 남긴다. 처리된 신고를 다시 신고하면 돌아온다")
    @WithUserDetails("admin")
    void resolveOnlySeen() throws Exception {
        Member third = memberService.findByUsername("admin").get();
        report(reporter, gameId, GameReportReason.SPAM, null);
        report(other, gameId, GameReportReason.SPAM, null);
        String seenUntil = lastReportedAt();

        report(other, gameId, GameReportReason.PRIVACY, "고친 내용"); // 이미 본 신고를 고쳤다
        report(third, gameId, GameReportReason.BROKEN, null);

        resolve(seenUntil).andExpect(jsonPath("$.data.remainingCount").value(2));
        getReports().andExpect(jsonPath("$.data.content[*].reporterId")
                .value(Matchers.contains((int) third.getId(), (int) other.getId())));

        resolve(lastReportedAt()).andExpect(jsonPath("$.data.remainingCount").value(0));
        mvc.perform(get(ADM_URL + "/reported")).andExpect(jsonPath("$.data.content[?(@.game.id == %d)]".formatted(gameId)).isEmpty());

        report(reporter, gameId, GameReportReason.SPAM, null); // 처음과 똑같이 다시 신고했다
        getReports().andExpect(jsonPath("$.data.content[*].reporterId").value(Matchers.contains((int) reporter.getId())));
    }

    @Test
    @DisplayName("비공개로 바꾸면 신고도 처리되어, 비공개를 풀어도 다시 나오지 않는다. 다른 게임의 신고는 그대로다")
    @WithUserDetails("admin")
    void hideResolves() throws Exception {
        long secondId = publish(other, "다른 게임");
        report(reporter, gameId, GameReportReason.SPAM, null);
        report(reporter, secondId, GameReportReason.SPAM, null);

        mvc.perform(post(ADM_URL + "/" + gameId + "/hide")).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("HIDDEN"));
        mvc.perform(post(ADM_URL + "/" + gameId + "/unhide")).andExpect(jsonPath("$.data.status").value("PUBLISHED"));

        mvc.perform(get(ADM_URL + "/reported"))
                .andExpect(jsonPath("$.data.content[*].game.id").value(Matchers.contains((int) secondId)));
    }

    @Test
    @DisplayName("제작자는 신고를 볼 수 없다. 운영자 API는 403-1이고, 내 게임 목록과 공개 상세의 응답은 신고 전과 같다")
    @WithUserDetails("user1")
    void hiddenFromOwner() throws Exception {
        String mine = body("/api/v1/game-apps/mine");
        String detail = body("/api/v1/game-apps/" + gameId);

        report(reporter, gameId, GameReportReason.OTHER, "신고 내용");

        assertThat(body("/api/v1/game-apps/mine")).isEqualTo(mine);
        assertThat(body("/api/v1/game-apps/" + gameId)).isEqualTo(detail);
        for (String url : new String[]{"/reported", "/" + gameId + "/reports"})
            mvc.perform(get(ADM_URL + url)).andExpect(status().isForbidden()).andExpect(jsonPath("$.resultCode").value("403-1"));
        mvc.perform(post(ADM_URL + "/" + gameId + "/reports/resolve")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"seenUntil\": \"2100-01-01T00:00:00\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.resultCode").value("403-1"));
    }

    String body(String url) throws Exception {
        flush();
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("비로그인은 신고할 수 없다 (401-1)")
    @WithAnonymousUser
    void requiresLogin() throws Exception {
        postReport(gameId, "{\"reason\": \"SPAM\"}").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.resultCode").value("401-1"));
    }
}
