package com.back.domain.member.record.controller;

import com.back.domain.game.game.entity.Game;
import com.back.domain.game.game.entity.GameEndReason;
import com.back.domain.game.game.entity.GameResult;
import com.back.domain.game.game.repository.GameRepository;
import com.back.domain.game.game.service.GameService;
import com.back.domain.member.member.entity.Member;
import com.back.domain.member.member.service.MemberService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithUserDetails;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class ApiV1MemberRecordControllerTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private GameService gameService;
    @Autowired
    private GameRepository gameRepository;
    @Autowired
    private MemberService memberService;

    // 대전을 시작하고 끝낸다. 정렬을 확인할 수 있게 끝난 시각(endedAt)만 원하는 값으로 바꾼다.
    private Game finishedGame(String username, GameResult result, GameEndReason endReason, LocalDateTime endedAt) {
        Member member = memberService.findByUsername(username).get();
        Game game = gameService.startForMember(member);

        gameService.finish(game, result, endReason);
        ReflectionTestUtils.setField(game, "endedAt", endedAt);

        return gameRepository.saveAndFlush(game);
    }

    @Test
    @DisplayName("내 대전 목록, 끝난 내 대전만 최근에 끝난 순으로 나온다")
    @WithUserDetails("user1")
    void t1() throws Exception {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 12, 0);

        Game oldest = finishedGame("user1", GameResult.LOSE, GameEndReason.SURRENDER, base);
        Game newest = finishedGame("user1", GameResult.WIN, GameEndReason.NO_WORD, base.plusDays(2));
        Game middle = finishedGame("user1", GameResult.WIN, GameEndReason.NO_WORD, base.plusDays(1));

        // 목록에 나오면 안 되는 대전: 진행 중인 내 대전, 다른 회원의 끝난 대전
        gameService.startForMember(memberService.findByUsername("user1").get());
        finishedGame("user2", GameResult.WIN, GameEndReason.NO_WORD, base.plusDays(3));

        ResultActions resultActions = mvc
                .perform(get("/api/v1/members/me/games"))
                .andDo(print());

        resultActions
                .andExpect(handler().handlerType(ApiV1MemberRecordController.class))
                .andExpect(handler().methodName("getGames"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCode").value("200-1"))
                .andExpect(jsonPath("$.msg").value("내 대전 목록입니다."))
                .andExpect(jsonPath("$.data.content.length()").value(3))
                .andExpect(jsonPath("$.data.content[0].id").value(newest.getId()))
                .andExpect(jsonPath("$.data.content[1].id").value(middle.getId()))
                .andExpect(jsonPath("$.data.content[2].id").value(oldest.getId()))
                .andExpect(jsonPath("$.data.content[0].status").value("FINISHED"))
                .andExpect(jsonPath("$.data.content[0].result").value("WIN"))
                .andExpect(jsonPath("$.data.content[0].endReason").value("NO_WORD"))
                .andExpect(jsonPath("$.data.content[0].guest").value(false))
                .andExpect(jsonPath("$.data.content[0].createdAt").exists())
                .andExpect(jsonPath("$.data.content[0].endedAt").value(Matchers.startsWith("2026-12-03T12:00")))
                .andExpect(jsonPath("$.data.content[2].result").value("LOSE"))
                .andExpect(jsonPath("$.data.content[2].endReason").value("SURRENDER"))
                // 목록에서는 대전마다 턴을 조회하지 않는다(N+1 방지). 턴은 대전 하나를 조회할 때만 담긴다.
                .andExpect(jsonPath("$.data.content[0].turns").isEmpty())
                .andExpect(jsonPath("$.data.content[0].nextChar").doesNotExist())
                // nextChars는 null이 아니라 빈 목록이다. 화면이 null 검사 없이 길이만 보면 되게 하기 위해서다.
                // isEmpty()만 쓰면 null도 통과한다(ObjectUtils.isEmpty). 배열인지 먼저 확인해 "null이 아니라 빈 목록" 계약을 지킨다.
                .andExpect(jsonPath("$.data.content[0].nextChars").isArray())
                .andExpect(jsonPath("$.data.content[0].nextChars").isEmpty())
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(1))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(20))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(1));
    }

    @Test
    @DisplayName("내 대전 목록, 새 대전을 시작해 기권패로 끝난 이전 대전도 나온다")
    @WithUserDetails("user1")
    void t6() throws Exception {
        Member member = memberService.findByUsername("user1").get();

        Game abandoned = gameService.startForMember(member);
        gameService.startForMember(member); // 진행 중이던 대전은 기권패로 끝나고, 새 대전이 진행 중이 된다
        gameRepository.flush();

        mvc
                .perform(get("/api/v1/members/me/games"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(abandoned.getId()))
                .andExpect(jsonPath("$.data.content[0].result").value("LOSE"))
                .andExpect(jsonPath("$.data.content[0].endReason").value("SURRENDER"));
    }

    @Test
    @DisplayName("내 대전 목록, 페이징")
    @WithUserDetails("user1")
    void t2() throws Exception {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 12, 0);

        Game first = finishedGame("user1", GameResult.WIN, GameEndReason.NO_WORD, base);
        finishedGame("user1", GameResult.WIN, GameEndReason.NO_WORD, base.plusDays(1));
        finishedGame("user1", GameResult.WIN, GameEndReason.NO_WORD, base.plusDays(2));

        mvc
                .perform(get("/api/v1/members/me/games?page=2&pageSize=2"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(first.getId()))
                .andExpect(jsonPath("$.data.pageable.pageNumber").value(2))
                .andExpect(jsonPath("$.data.pageable.pageSize").value(2))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageable.totalPages").value(2));
    }

    @Test
    @DisplayName("내 대전 목록, 끝난 대전이 없으면 빈 목록")
    @WithUserDetails("user1")
    void t3() throws Exception {
        mvc
                .perform(get("/api/v1/members/me/games"))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0))
                .andExpect(jsonPath("$.data.pageable.totalElements").value(0));
    }

    @Test
    @DisplayName("내 대전 목록, page(1~1000)·pageSize(1~100)가 범위를 벗어나면 400-1")
    @WithUserDetails("user1")
    void t4() throws Exception {
        mvc
                .perform(get("/api/v1/members/me/games?page=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        mvc
                .perform(get("/api/v1/members/me/games?pageSize=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        mvc
                .perform(get("/api/v1/members/me/games?pageSize=101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        // page × pageSize(건너뛸 개수)가 int 범위를 넘는 값. 상한이 없으면 500-1이 난다. (WORD-65)
        mvc
                .perform(get("/api/v1/members/me/games?page=21474838&pageSize=100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        mvc
                .perform(get("/api/v1/members/me/games?page=1001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.resultCode").value("400-1"));

        // 상한(1000)까지는 정상 응답이다. 데이터가 없는 쪽이라 빈 목록이 온다.
        mvc
                .perform(get("/api/v1/members/me/games?page=1000"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("내 대전 목록, 로그인하지 않으면 401-1")
    void t5() throws Exception {
        mvc
                .perform(get("/api/v1/members/me/games"))
                .andDo(print())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.resultCode").value("401-1"))
                .andExpect(jsonPath("$.msg").value("로그인 후 이용해주세요."));
    }
}
